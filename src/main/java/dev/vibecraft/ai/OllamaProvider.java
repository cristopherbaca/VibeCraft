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

/** Ollama through its own API, which unlike its OpenAI-compatible one lets us ask for enough context. */
final class OllamaProvider implements AiProvider {
    /** VibeCraft's instructions and tools alone need more than Ollama's default. */
    private static final int CONTEXT = 32_768;

    @Override public String id() { return "ollama"; }
    @Override public String title() { return "Ollama"; }
    @Override public String about() { return "Models that run on this computer. Free and private. Install Ollama and download a model that supports tools; large builds need a capable one."; }
    @Override public String defaultUrl() { return "http://127.0.0.1:11434"; }
    @Override public KeyUse keyUse() { return KeyUse.OPTIONAL; }
    @Override public boolean runsLocally() { return true; }

    private Http http(Connection c, Supplier<String> key) throws AiException { return new Http(this, c, key, "Authorization", "Bearer ", Map.of()); }

    @Override public List<ModelInfo> models(Connection c, Supplier<String> key) throws AiException, InterruptedException {
        List<ModelInfo> out = new ArrayList<>();
        for (JsonElement e : list(http(c, key).get("/api/tags"), "models")) {
            JsonObject m = e.getAsJsonObject();
            String size = str(child(m, "details"), "parameter_size");
            out.add(new ModelInfo(str(m, "name"), str(m, "name") + (size.isEmpty() ? "" : " (" + size + ")"), new Capabilities()));
        }
        return out;
    }

    @Override public Capabilities inspect(Connection c, Supplier<String> key) throws AiException, InterruptedException {
        JsonObject r = http(c, key).post("/api/show", obj("model", c.model));
        Capabilities k = new Capabilities();
        k.streaming = k.structuredOutput = true;
        if (r.has("capabilities")) {
            JsonArray caps = list(r, "capabilities");
            k.tools = caps.contains(new JsonPrimitive("tools"));
            k.vision = caps.contains(new JsonPrimitive("vision"));
        }
        for (var e : child(r, "model_info").entrySet()) if (e.getKey().endsWith(".context_length")) k.contextTokens = e.getValue().getAsInt();
        return k;
    }

    @Override public AiBackend backend(Connection c, Supplier<String> key) throws AiException {
        Http http = http(c, key);
        Integer most = c.capabilities.contextTokens;
        int context = c.contextTokens > 0 ? c.contextTokens : most == null ? CONTEXT : Math.min(most, CONTEXT);
        return new SessionBackend((request, tools, answer) -> new Session(http, request, tools, answer, context), c.capabilities.needsTextTools());
    }

    /** One JSON object per line. */
    private static final class Message implements Http.Lines {
        final StringBuilder content = new StringBuilder(), thinking = new StringBuilder();
        final JsonArray calls = new JsonArray();
        String reason = "", problem = "";
        private boolean done;

        @Override public void accept(String line) {
            if (line.isBlank()) return;
            JsonObject e = JsonParser.parseString(line).getAsJsonObject();
            if (e.has("error")) { problem = str(e, "error"); done = true; return; }
            JsonObject m = child(e, "message");
            content.append(str(m, "content"));
            thinking.append(str(m, "thinking"));
            calls.addAll(list(m, "tool_calls"));
            if (Boolean.TRUE.equals(bool(e, "done"))) { done = true; reason = str(e, "done_reason"); }
        }
        @Override public boolean complete() { return done; }
    }

    private static final class Session implements ModelSession {
        private final Http http;
        private final AiBackend.Request request;
        private final JsonArray tools, messages = new JsonArray();
        private final JsonObject answer;
        private final int context;
        private final Set<String> optional = new LinkedHashSet<>();

        Session(Http http, AiBackend.Request request, JsonArray tools, JsonObject answer, int context) {
            this.http = http;
            this.request = request;
            this.tools = functions(tools);
            this.answer = answer;
            this.context = context;
            if (answer != null) optional.add("format");
            messages.add(obj("role", "system", "content", request.system()));
        }

        @Override public void user(String text) { messages.add(obj("role", "user", "content", text)); }

        private JsonObject body() {
            JsonObject b = obj("model", request.model(), "messages", messages, "stream", true, "options", obj("num_ctx", context));
            if (!tools.isEmpty()) b.add("tools", tools);
            if (optional.contains("format")) b.add("format", answer);
            return b;
        }

        @Override public Reply next(BooleanSupplier cancelled) throws AiException, InterruptedException {
            trim(messages, context);
            Message m = Http.adapting(optional, () -> http.stream("/api/chat", body(), cancelled, Message::new));
            if (!m.problem.isEmpty()) throw new AiException(AiException.Kind.UNAVAILABLE, "Ollama reported an error: " + m.problem);
            boolean cut = m.reason.equals("length");
            JsonObject echo = obj("role", "assistant", "content", m.content.toString());
            List<Call> calls = new ArrayList<>();
            if (!cut) for (JsonElement e : m.calls) {
                JsonObject f = child(e.getAsJsonObject(), "function");
                JsonElement args = f.get("arguments");
                boolean ok = args == null || args.isJsonObject();
                calls.add(new Call("", str(f, "name"), args != null && ok ? args.getAsJsonObject() : new JsonObject(), ok ? null : "The arguments must be a JSON object. Send the call again."));
            }
            if (!calls.isEmpty()) {
                echo.add("tool_calls", m.calls);
                if (!m.thinking.isEmpty()) echo.addProperty("thinking", m.thinking.toString());
            }
            if (!calls.isEmpty() || !m.content.isEmpty()) messages.add(echo);
            return new Reply(ChatCompletionsProvider.withoutThinking(m.content.toString()), calls, cut);
        }

        @Override public void results(List<Call> calls, List<ToolRunner.Result> results) {
            for (int i = 0; i < calls.size(); i++) messages.add(obj("role", "tool", "tool_name", calls.get(i).name(), "content", (results.get(i).error() ? "Error: " : "") + results.get(i).text()));
        }
    }
}
