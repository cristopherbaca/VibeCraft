package dev.vibecraft.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static dev.vibecraft.ai.Wire.*;

/** OpenAI through the Responses API. Chat Completions does not combine tools with reasoning on its newer models. */
final class OpenAiProvider implements AiProvider {
    @Override public String id() { return "openai"; }
    @Override public String title() { return "OpenAI"; }
    @Override public String about() { return "GPT models, with an API key from platform.openai.com. API use is billed there per request; a ChatGPT Plus or Pro subscription does not include it."; }
    @Override public String defaultUrl() { return "https://api.openai.com/v1"; }
    @Override public String keyVariable() { return "OPENAI_API_KEY"; }

    private Http http(Connection c, Supplier<String> key) throws AiException { return new Http(this, c, key, "Authorization", "Bearer ", Map.of()); }

    /** The list says nothing about abilities, so models that clearly do something else than chat are only recognised by name. */
    @Override public List<ModelInfo> models(Connection c, Supplier<String> key) throws AiException, InterruptedException {
        List<JsonObject> all = new ArrayList<>();
        for (JsonElement e : list(http(c, key).get("/models"), "data")) all.add(e.getAsJsonObject());
        all.sort(Comparator.comparingLong((JsonObject m) -> m.has("created") ? m.get("created").getAsLong() : 0).reversed());
        return all.stream().map(m -> str(m, "id")).filter(id -> !id.matches("(?i).*(embedding|whisper|tts|dall-e|image|audio|realtime|moderation|transcribe|sora|davinci|babbage).*"))
                .map(id -> new ModelInfo(id, id, new Capabilities())).toList();
    }

    @Override public AiBackend backend(Connection c, Supplier<String> key) throws AiException {
        Http http = http(c, key);
        return new SessionBackend((request, tools, answer) -> new Session(http, request, tools), c.capabilities.needsTextTools());
    }

    /** Collects the finished output items of one streamed response. */
    private static final class Response implements Http.Lines {
        final JsonArray output = new JsonArray();
        String end = "", problem = "";

        @Override public void accept(String line) {
            String data = Http.data(line);
            if (!data.startsWith("{")) return;
            JsonObject e = JsonParser.parseString(data).getAsJsonObject();
            switch (str(e, "type")) {
                case "response.output_item.done" -> output.add(e.getAsJsonObject("item"));
                case "response.completed", "response.incomplete", "response.failed" -> {
                    end = str(e, "type");
                    JsonObject r = child(e, "response");
                    problem = str(child(r, "error"), "message") + str(child(r, "incomplete_details"), "reason");
                }
                case "error" -> { end = "error"; problem = str(e, "message") + str(child(e, "error"), "message"); }
                default -> { }
            }
        }
        @Override public boolean complete() { return !end.isEmpty(); }
    }

    private static final class Session implements ModelSession {
        private final Http http;
        private final AiBackend.Request request;
        private final JsonArray tools = new JsonArray(), input = new JsonArray();
        private final Set<String> optional = new LinkedHashSet<>(List.of("encrypted", "reasoning"));

        Session(Http http, AiBackend.Request request, JsonArray defs) {
            this.http = http;
            this.request = request;
            for (JsonElement e : defs) {
                JsonObject t = e.getAsJsonObject();
                tools.add(obj("type", "function", "name", str(t, "name"), "description", str(t, "description"), "parameters", child(t, "input_schema"), "strict", false));
            }
        }

        @Override public void user(String text) { input.add(obj("role", "user", "content", text)); }

        private JsonObject body() {
            JsonObject b = obj("model", request.model(), "instructions", request.system(), "input", input, "stream", true, "store", false); // nothing is kept at OpenAI for later requests
            if (!tools.isEmpty()) b.add("tools", tools);
            if (optional.contains("encrypted")) b.add("include", array(new com.google.gson.JsonPrimitive("reasoning.encrypted_content")));
            if (optional.contains("reasoning")) b.add("reasoning", obj("effort", request.effort().matches("low|medium") ? request.effort() : "high"));
            return b;
        }

        @Override public Reply next(BooleanSupplier cancelled) throws AiException, InterruptedException {
            Response r = Http.adapting(optional, () -> http.stream("/responses", body(), cancelled, Response::new));
            if (r.end.equals("error") || r.end.equals("response.failed")) throw new AiException(AiException.Kind.UNAVAILABLE, "OpenAI could not finish the answer. " + r.problem);
            boolean cut = r.end.equals("response.incomplete");
            if (cut && r.problem.contains("content_filter")) throw new AiException("The model declined this request. Try rephrasing it.");
            StringBuilder text = new StringBuilder();
            List<Call> calls = new ArrayList<>();
            for (JsonElement e : r.output) {
                JsonObject item = e.getAsJsonObject();
                input.add(item); // unchanged, with its encrypted reasoning
                if (str(item, "type").equals("function_call")) calls.add(ModelSession.call(str(item, "call_id"), str(item, "name"), str(item, "arguments")));
                for (JsonElement part : list(item, "content")) {
                    text.append(str(part.getAsJsonObject(), "text"));
                    if (str(part.getAsJsonObject(), "type").equals("refusal")) throw new AiException("The model declined this request. Try rephrasing it.");
                }
            }
            return new Reply(text.toString(), calls, cut);
        }

        @Override public void results(List<Call> calls, List<ToolRunner.Result> results) {
            for (int i = 0; i < calls.size(); i++) input.add(obj("type", "function_call_output", "call_id", calls.get(i).id(), "output", (results.get(i).error() ? "Error: " : "") + results.get(i).text()));
        }
    }
}
