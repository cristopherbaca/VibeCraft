package dev.vibecraft.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static dev.vibecraft.ai.Wire.*;

/** Any service that speaks OpenAI's Chat Completions format: OpenRouter, vLLM, llama.cpp, company gateways and so on. */
class ChatCompletionsProvider implements AiProvider {
    @Override public String id() { return "custom"; }
    @Override public String title() { return "Custom API"; }
    @Override public String about() { return "Any OpenAI-compatible service. Enter its address (often ending in /v1). Costs depend on that service. A key is only needed if the service asks for one."; }
    @Override public KeyUse keyUse() { return KeyUse.OPTIONAL; }

    final Http http(Connection c, Supplier<String> key) throws AiException {
        return c.keyHeader.isBlank() ? Http.bearer(this, c, key) : new Http(this, c, key, c.keyHeader, "", Map.of());
    }

    @Override public List<ModelInfo> models(Connection c, Supplier<String> key) throws AiException, InterruptedException {
        List<ModelInfo> out = new ArrayList<>();
        for (JsonElement e : list(http(c, key).get("/models"), "data")) {
            JsonObject m = e.getAsJsonObject();
            Capabilities k = new Capabilities();
            k.contextTokens = num(m, "context_length"); // OpenRouter and some others tell; most do not
            if (m.has("supported_parameters")) k.tools = list(m, "supported_parameters").contains(new JsonPrimitive("tools"));
            out.add(new ModelInfo(str(m, "id"), str(m, "name").isEmpty() ? str(m, "id") : str(m, "name"), k));
        }
        return out;
    }

    @Override public AiBackend backend(Connection c, Supplier<String> key) throws AiException {
        Http http = http(c, key);
        int context = c.contextTokens > 0 ? c.contextTokens : c.capabilities.contextTokens == null ? 0 : c.capabilities.contextTokens;
        return new SessionBackend((request, tools, answer) -> new Session(http, chatPath(), request, tools, answer, context), c.capabilities.needsTextTools());
    }

    String chatPath() { return "/chat/completions"; }

    /** Puts one streamed message together. Fields this code does not know are kept, because some services want them back. */
    private static final class Message implements Http.Lines {
        private static final int MAX_CALLS = 200;
        private static final Set<String> KNOWN = Set.of("index", "id", "type", "function");
        final JsonObject message = obj("role", "assistant", "content", "");
        final List<JsonObject> calls = new ArrayList<>();
        String finish = "", problem = "";
        private boolean done;

        @Override public void accept(String line) {
            String data = Http.data(line);
            if (data.equals("[DONE]")) { done = true; return; }
            if (!data.startsWith("{")) return;
            JsonObject e = JsonParser.parseString(data).getAsJsonObject();
            if (e.has("error") && !e.get("error").isJsonNull()) {
                problem = e.get("error").isJsonObject() ? str(child(e, "error"), "message") : e.get("error").toString();
                done = true;
                return;
            }
            for (JsonElement ce : list(e, "choices")) {
                JsonObject choice = ce.getAsJsonObject(), delta = child(choice, "delta");
                if (!str(choice, "finish_reason").isEmpty()) finish = str(choice, "finish_reason");
                for (String field : List.of("content", "reasoning_content")) if (!str(delta, field).isEmpty()) message.addProperty(field, str(message, field) + str(delta, field));
                for (JsonElement part : list(delta, "tool_calls")) addToCall(part.getAsJsonObject());
            }
        }

        /** A call comes in parts: its name first, then its arguments piece by piece. Parts without an index are complete calls. */
        private void addToCall(JsonObject part) {
            int index = num(part, "index") == null ? calls.size() : Math.clamp(num(part, "index"), 0, MAX_CALLS);
            while (calls.size() <= index) calls.add(obj("id", "", "type", "function", "function", obj("name", "", "arguments", "")));
            JsonObject call = calls.get(index), function = call.getAsJsonObject("function"), more = child(part, "function");
            if (!str(part, "id").isEmpty()) call.addProperty("id", str(part, "id"));
            if (!str(more, "name").isEmpty()) function.addProperty("name", str(more, "name"));
            JsonElement arguments = more.get("arguments");
            if (arguments != null && !arguments.isJsonNull()) function.addProperty("arguments", str(function, "arguments") + (arguments.isJsonObject() ? arguments.toString() : str(more, "arguments")));
            for (var extra : part.entrySet()) if (!KNOWN.contains(extra.getKey())) call.add(extra.getKey(), extra.getValue());
        }

        @Override public boolean complete() { return done || !finish.isEmpty(); }
    }

    private static final class Session implements ModelSession {
        private final Http http;
        private final String path;
        private final AiBackend.Request request;
        private final JsonArray tools, messages = new JsonArray();
        private final JsonObject answer;
        private final int context;
        private final Set<String> optional = new LinkedHashSet<>();

        Session(Http http, String path, AiBackend.Request request, JsonArray tools, JsonObject answer, int context) {
            this.http = http;
            this.path = path;
            this.request = request;
            this.tools = functions(tools);
            this.answer = answer;
            this.context = context;
            if (answer != null) optional.add("response_format");
            messages.add(obj("role", "system", "content", request.system()));
        }

        @Override public void user(String text) { messages.add(obj("role", "user", "content", text)); }

        private JsonObject body() {
            JsonObject b = obj("model", request.model(), "messages", messages, "stream", true);
            if (!tools.isEmpty()) b.add("tools", tools);
            if (optional.contains("response_format")) b.add("response_format", obj("type", "json_schema", "json_schema", obj("name", "step", "schema", answer)));
            return b;
        }

        @Override public Reply next(BooleanSupplier cancelled) throws AiException, InterruptedException {
            if (context > 0) trim(messages, context);
            Message m = Http.adapting(optional, () -> http.stream(path, body(), cancelled, Message::new));
            if (!m.problem.isEmpty()) throw new AiException(AiException.Kind.UNAVAILABLE, "The AI service reported an error: " + m.problem);
            if (m.finish.equals("content_filter")) throw declined();
            boolean cut = m.finish.equals("length");
            List<Call> calls = new ArrayList<>();
            if (!cut) for (JsonObject c : m.calls) {
                JsonObject f = c.getAsJsonObject("function");
                if (str(f, "name").isEmpty()) continue;
                if (str(c, "id").isEmpty()) c.addProperty("id", "call_" + messages.size() + "_" + calls.size());
                Call call = ModelSession.call(str(c, "id"), str(f, "name"), str(f, "arguments"));
                if (call.problem() != null) f.addProperty("arguments", "{}"); // servers reject history with broken JSON
                calls.add(call);
            }
            if (calls.isEmpty()) m.message.remove("reasoning_content"); // only wanted back between tool calls
            else {
                JsonArray echo = new JsonArray();
                for (JsonObject c : m.calls) if (!str(c.getAsJsonObject("function"), "name").isEmpty()) echo.add(c);
                m.message.add("tool_calls", echo);
            }
            if (!calls.isEmpty() || !str(m.message, "content").isEmpty()) messages.add(m.message);
            return new Reply(withoutThinking(str(m.message, "content")), calls, cut);
        }

        @Override public void results(List<Call> calls, List<ToolRunner.Result> results) {
            for (int i = 0; i < calls.size(); i++) messages.add(obj("role", "tool", "tool_call_id", calls.get(i).id(), "content", content(results.get(i))));
        }
    }

    /** Some local servers leave the model's private thinking in the text. */
    static String withoutThinking(String s) { return s.replaceFirst("(?s)^\\s*<think>.*?</think>\\s*", ""); }
}
