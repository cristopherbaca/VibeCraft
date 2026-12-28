package dev.vibecraft.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static dev.vibecraft.ai.Wire.*;

/**
 * Claude through the Messages API with the player's own API key.
 *
 * <p>Uses the JDK HTTP client rather than Anthropic's Java SDK: the SDK brings its own Kotlin and Jackson, which
 * would clash with Kotlin for Forge (required by Slice &amp; Dice) inside one game instance.
 */
final class AnthropicProvider implements AiProvider {
    @Override public String id() { return "anthropic"; }
    @Override public String title() { return "Claude"; }
    @Override public String about() { return "Anthropic's models, with an API key from platform.claude.com. Use is billed to that account per request, not to a Claude subscription."; }
    @Override public String defaultUrl() { return "https://api.anthropic.com"; }
    @Override public String keyVariable() { return "ANTHROPIC_API_KEY"; }

    private Http http(Connection c, Supplier<String> key) throws AiException {
        return new Http(this, c, key, "x-api-key", "", Map.of("anthropic-version", "2023-06-01", "anthropic-beta", "server-side-fallback-2026-07-01"));
    }

    @Override public List<ModelInfo> models(Connection c, Supplier<String> key) throws AiException, InterruptedException {
        List<ModelInfo> out = new ArrayList<>();
        for (JsonElement e : list(http(c, key).get("/v1/models?limit=1000"), "data")) out.add(info(e.getAsJsonObject()));
        return out;
    }

    @Override public Capabilities inspect(Connection c, Supplier<String> key) throws AiException, InterruptedException {
        return info(http(c, key).get("/v1/models/" + java.net.URLEncoder.encode(c.model, java.nio.charset.StandardCharsets.UTF_8))).capabilities();
    }

    private static ModelInfo info(JsonObject m) {
        Capabilities k = new Capabilities();
        JsonObject caps = child(m, "capabilities");
        k.tools = k.streaming = true;
        k.vision = bool(child(caps, "image_input"), "supported");
        k.structuredOutput = bool(child(caps, "structured_outputs"), "supported");
        Boolean adaptive = bool(child(child(child(caps, "thinking"), "types"), "adaptive"), "supported"), effort = bool(child(caps, "effort"), "supported");
        k.effort = adaptive == null || effort == null ? null : adaptive && effort;
        k.contextTokens = num(m, "max_input_tokens");
        k.maxOutputTokens = num(m, "max_tokens");
        String name = str(m, "display_name");
        return new ModelInfo(str(m, "id"), name.isEmpty() ? str(m, "id") : name, k);
    }

    @Override public AiBackend backend(Connection c, Supplier<String> key) throws AiException {
        Http http = http(c, key);
        return new SessionBackend((request, tools, answer) -> new Session(http, c, request, tools), false);
    }

    private static final class Session implements ModelSession {
        private final Http http;
        private final AiBackend.Request request;
        private final JsonArray tools, messages = new JsonArray(); // append-only: editing history would invalidate thinking blocks and the cache
        private final Set<String> optional = new LinkedHashSet<>(List.of("fallback"));
        private final int maxTokens;

        Session(Http http, Connection c, AiBackend.Request request, JsonArray tools) {
            this.http = http;
            this.request = request;
            this.tools = tools.deepCopy();
            for (JsonElement t : this.tools) t.getAsJsonObject().addProperty("eager_input_streaming", true);
            Integer most = c.capabilities.maxOutputTokens;
            maxTokens = Math.min(64_000, most == null || most < 1 ? 64_000 : most);
            if (!Boolean.FALSE.equals(c.capabilities.effort)) optional.addAll(List.of("thinking", "effort"));
        }

        @Override public void user(String text) { messages.add(obj("role", "user", "content", array(obj("type", "text", "text", text)))); }

        private JsonObject body() {
            JsonObject b = obj("model", request.model(), "max_tokens", maxTokens, "stream", true, "system", request.system(), "messages", messages, "cache_control", obj("type", "ephemeral"));
            if (!tools.isEmpty()) b.add("tools", tools);
            if (optional.contains("thinking")) b.add("thinking", obj("type", "adaptive"));
            if (optional.contains("effort")) b.add("output_config", obj("effort", request.effort()));
            if (optional.contains("fallback")) b.addProperty("fallbacks", "default");
            return b;
        }

        @Override public Reply next(BooleanSupplier cancelled) throws AiException, InterruptedException {
            while (true) {
                SseMessage reply = Http.adapting(optional, () -> http.stream("/v1/messages", body(), cancelled, SseMessage::new));
                JsonArray content = echoable(reply.content());
                boolean callsReady = "tool_use".equals(reply.stopReason());
                // A reply cut off inside a tool call has no result to answer it with, and the API rejects unanswered calls.
                JsonArray echo = callsReady ? content : withoutToolCalls(content);
                if (!echo.isEmpty()) messages.add(obj("role", "assistant", "content", echo));
                switch (reply.stopReason()) {
                    case "refusal" -> throw new AiException("Claude declined this request. Try rephrasing it.");
                    case "pause_turn" -> { continue; }
                    default -> { }
                }
                StringBuilder text = new StringBuilder();
                List<Call> calls = new ArrayList<>();
                for (JsonElement e : echo) {
                    JsonObject block = e.getAsJsonObject();
                    if (type(block).equals("text")) text.append(str(block, "text"));
                    else if (type(block).equals("tool_use")) calls.add(new Call(str(block, "id"), str(block, "name"), child(block, "input"), reply.malformed.contains(str(block, "id")) ? "The arguments were not valid JSON. Send the call again." : null));
                }
                return new Reply(text.toString(), calls, "max_tokens".equals(reply.stopReason()));
            }
        }

        @Override public void results(List<Call> calls, List<ToolRunner.Result> results) {
            if (calls.isEmpty()) return;
            JsonArray content = new JsonArray();
            for (int i = 0; i < calls.size(); i++) {
                JsonObject r = obj("type", "tool_result", "tool_use_id", calls.get(i).id(), "content", results.get(i).text());
                if (results.get(i).error()) r.addProperty("is_error", true);
                content.add(r);
            }
            messages.add(obj("role", "user", "content", content));
        }
    }

    private static JsonArray withoutToolCalls(JsonArray content) {
        JsonArray out = new JsonArray();
        for (JsonElement e : content) if (!type(e).equals("tool_use")) out.add(e);
        return out;
    }

    /** After a mid-reply model fallback, the declined model's private blocks must not be sent back or executed. */
    static JsonArray echoable(JsonArray content) {
        int boundary = -1;
        for (int i = 0; i < content.size(); i++) if (type(content.get(i)).equals("fallback")) boundary = i;
        if (boundary < 0) return content;
        JsonArray out = new JsonArray();
        for (int i = 0; i < content.size(); i++) {
            String type = type(content.get(i));
            if (i >= boundary || type.equals("text") || type.equals("fallback")) out.add(content.get(i));
        }
        return out;
    }

    private static String type(JsonElement e) { return str(e.getAsJsonObject(), "type"); }
}
