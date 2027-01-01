package dev.vibecraft.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static dev.vibecraft.ai.Wire.*;

/** Google Gemini through the Interactions API, without keeping the conversation at Google. */
final class GeminiProvider implements AiProvider {
    @Override public String id() { return "gemini"; }
    @Override public String title() { return "Gemini"; }
    @Override public String about() { return "Google's models, with an API key from aistudio.google.com. Free use is limited and larger use is billed there; a Google AI subscription does not lift those limits."; }
    @Override public String defaultUrl() { return "https://generativelanguage.googleapis.com/v1beta"; }
    @Override public String keyVariable() { return "GEMINI_API_KEY"; }

    private Http http(Connection c, Supplier<String> key) throws AiException { return new Http(this, c, key, "x-goog-api-key", "", Map.of()); }

    @Override public List<ModelInfo> models(Connection c, Supplier<String> key) throws AiException, InterruptedException {
        Http http = http(c, key);
        List<ModelInfo> out = new ArrayList<>();
        String page = "";
        do {
            JsonObject r = http.get("/models?pageSize=1000" + (page.isEmpty() ? "" : "&pageToken=" + URLEncoder.encode(page, StandardCharsets.UTF_8)));
            for (JsonElement e : list(r, "models")) {
                JsonObject m = e.getAsJsonObject();
                String id = str(m, "name").replaceFirst("^models/", ""), methods = list(m, "supportedGenerationMethods").toString();
                if (!methods.contains("generateContent") || id.matches("(?i).*(embedding|image|tts|audio|live|veo|imagen).*")) continue;
                Capabilities k = new Capabilities();
                k.contextTokens = num(m, "inputTokenLimit");
                k.maxOutputTokens = num(m, "outputTokenLimit");
                k.effort = bool(m, "thinking");
                out.add(new ModelInfo(id, str(m, "displayName").isEmpty() ? id : str(m, "displayName"), k));
            }
            page = str(r, "nextPageToken");
        } while (!page.isEmpty());
        return out;
    }

    @Override public AiBackend backend(Connection c, Supplier<String> key) throws AiException {
        Http http = http(c, key);
        return new SessionBackend((request, tools, answer) -> new Session(http, request, tools, !Boolean.FALSE.equals(c.capabilities.effort)), c.capabilities.needsTextTools());
    }

    private static final class Session implements ModelSession {
        private final Http http;
        private final AiBackend.Request request;
        private final JsonArray tools = new JsonArray(), input = new JsonArray();
        private final Set<String> optional = new LinkedHashSet<>();

        Session(Http http, AiBackend.Request request, JsonArray defs, boolean thinking) {
            this.http = http;
            this.request = request;
            if (thinking) optional.add("thinking");
            for (JsonElement e : defs) {
                JsonObject t = e.getAsJsonObject();
                tools.add(obj("type", "function", "name", str(t, "name"), "description", str(t, "description"), "parameters", child(t, "input_schema")));
            }
        }

        @Override public void user(String text) { input.add(obj("type", "user_input", "content", text)); }

        private JsonObject body() {
            JsonObject b = obj("model", request.model(), "system_instruction", request.system(), "input", input, "store", false);
            if (!tools.isEmpty()) b.add("tools", tools);
            if (optional.contains("thinking")) b.add("generation_config", obj("thinking_level", effort(request)));
            return b;
        }

        /** Not streamed: the steps have to go back exactly as they came, signatures included. */
        @Override public Reply next(BooleanSupplier cancelled) throws AiException, InterruptedException {
            JsonObject r = Http.adapting(optional, () -> http.ask("/interactions", body(), cancelled));
            String status = str(r, "status");
            if (status.equals("failed") || status.equals("cancelled")) throw new AiException(AiException.Kind.UNAVAILABLE, "Gemini could not finish the answer. " + str(child(r, "error"), "message"));
            StringBuilder text = new StringBuilder();
            List<Call> calls = new ArrayList<>();
            for (JsonElement e : list(r, "steps")) {
                JsonObject step = e.getAsJsonObject();
                input.add(step);
                if (str(step, "type").equals("function_call")) {
                    JsonElement args = step.get("arguments");
                    calls.add(ModelSession.call(str(step, "id"), str(step, "name"), args == null ? "" : args.isJsonPrimitive() ? args.getAsString() : args.toString()));
                }
                if (str(step, "type").equals("model_output")) for (JsonElement part : list(step, "content")) text.append(str(part.getAsJsonObject(), "text"));
            }
            return new Reply(text.toString(), calls, status.startsWith("incomplete") || status.equals("requires_continuation"));
        }

        @Override public void results(List<Call> calls, List<ToolRunner.Result> results) {
            for (int i = 0; i < calls.size(); i++) {
                JsonObject r = obj("type", "function_result", "name", calls.get(i).name(), "call_id", calls.get(i).id(), "result", array(obj("type", "text", "text", results.get(i).text())));
                if (results.get(i).error()) r.addProperty("is_error", true);
                input.add(r);
            }
        }
    }
}
