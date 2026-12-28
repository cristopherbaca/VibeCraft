package dev.vibebuilding.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Iterator;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Agent loop on the Claude Messages API with the player's own API key.
 *
 * <p>Uses the JDK HTTP client rather than Anthropic's Java SDK: the SDK brings its own Kotlin and Jackson, which
 * would clash with Kotlin for Forge (required by Slice &amp; Dice) inside one game instance.
 */
public final class AnthropicApiBackend implements AiBackend {
    private static final int MAX_TOKENS = 64_000;
    private static final int ATTEMPTS = 4;
    /** The API sends pings while it works, so a long silence means the connection is dead. */
    Duration idleLimit = Duration.ofMinutes(2);

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
    private final URI base;
    private final Supplier<String> apiKey;

    public AnthropicApiBackend(Supplier<String> apiKey) { this(URI.create("https://api.anthropic.com"), apiKey); }

    AnthropicApiBackend(URI base, Supplier<String> apiKey) {
        this.base = base;
        this.apiKey = apiKey;
    }

    @Override
    public String run(Request request, ToolRunner tools, BooleanSupplier cancelled) throws AiException, InterruptedException {
        JsonArray toolDefs = tools.definitions().deepCopy();
        for (JsonElement t : toolDefs) t.getAsJsonObject().addProperty("eager_input_streaming", true);
        JsonArray messages = new JsonArray(); // append-only: editing history would invalidate thinking blocks and the cache
        messages.add(message("user", text(request.prompt())));

        for (int turn = 0; turn < request.maxTurns(); turn++) {
            JsonObject body = new JsonObject();
            body.addProperty("model", request.model());
            body.addProperty("max_tokens", MAX_TOKENS);
            body.addProperty("stream", true);
            body.addProperty("system", request.system());
            body.add("tools", toolDefs);
            body.add("messages", messages);
            body.add("cache_control", object("type", "ephemeral"));
            body.add("thinking", object("type", "adaptive"));
            body.add("output_config", object("effort", request.effort()));
            body.addProperty("fallbacks", "default");

            SseMessage reply = send(body, cancelled);
            JsonArray content = reply.content();
            JsonArray echo = echoable(content);
            // A reply cut off inside a tool call has no result to answer it with, and the API rejects unanswered calls.
            if ("max_tokens".equals(reply.stopReason())) echo = withoutToolCalls(echo);
            if (!echo.isEmpty()) messages.add(message("assistant", echo));

            switch (reply.stopReason()) {
                case "tool_use" -> {
                    JsonArray results = new JsonArray();
                    for (JsonElement e : echoable(content)) {
                        JsonObject block = e.getAsJsonObject();
                        if (!"tool_use".equals(block.get("type").getAsString())) continue;
                        if (cancelled.getAsBoolean()) throw new InterruptedException();
                        ToolRunner.Result r = tools.run(block.get("name").getAsString(), block.getAsJsonObject("input"));
                        JsonObject result = object("type", "tool_result");
                        result.addProperty("tool_use_id", block.get("id").getAsString());
                        result.addProperty("content", r.text());
                        if (r.error()) result.addProperty("is_error", true);
                        results.add(result);
                    }
                    messages.add(message("user", results));
                }
                case "refusal" -> throw new AiException("Claude declined this request. Try rephrasing it.");
                case "max_tokens" -> messages.add(message("user", text("Your last message was cut off. Continue in smaller steps.")));
                case "pause_turn" -> { }
                default -> { return finalText(content); }
            }
        }
        throw new AiException("Stopped after " + request.maxTurns() + " steps without finishing. Everything built so far is still there; /claude undo reverts it.");
    }

    @Override
    public String test(String model) throws AiException, InterruptedException {
        HttpResponse<String> r;
        try {
            r = http.send(base("/v1/models/" + model).GET().timeout(Duration.ofSeconds(20)).build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw offline();
        }
        if (r.statusCode() == 404) throw new AiException("Your key works, but the model \"" + model + "\" is not available to it.");
        if (r.statusCode() != 200) throw failure(r.statusCode(), r.body());
        return JsonParser.parseString(r.body()).getAsJsonObject().get("display_name").getAsString();
    }

    static JsonArray withoutToolCalls(JsonArray content) {
        JsonArray out = new JsonArray();
        for (JsonElement e : content) if (!"tool_use".equals(e.getAsJsonObject().get("type").getAsString())) out.add(e);
        return out;
    }

    private SseMessage send(JsonObject body, BooleanSupplier cancelled) throws AiException, InterruptedException {
        HttpRequest request = base("/v1/messages")
                .header("content-type", "application/json")
                .header("anthropic-beta", "server-side-fallback-2026-07-01")
                .timeout(Duration.ofMinutes(10))
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
        for (int attempt = 1; ; attempt++) {
            if (cancelled.getAsBoolean()) throw new InterruptedException();
            try {
                HttpResponse<Stream<String>> response = http.send(request, HttpResponse.BodyHandlers.ofLines());
                try (Stream<String> lines = response.body()) {
                    if (response.statusCode() == 200) {
                        SseMessage message = new SseMessage();
                        AtomicLong lastLine = new AtomicLong(System.nanoTime());
                        Thread guard = Thread.ofVirtual().start(() -> {
                            try {
                                while (!cancelled.getAsBoolean() && System.nanoTime() - lastLine.get() < idleLimit.toNanos()) Thread.sleep(100);
                                lines.close(); // unblocks the reader below
                            } catch (InterruptedException e) { /* the reply is complete */ }
                        });
                        try {
                        for (Iterator<String> it = lines.iterator(); it.hasNext(); ) {
                            if (cancelled.getAsBoolean()) throw new InterruptedException();
                            String line = it.next();
                            lastLine.set(System.nanoTime());
                            if (line.startsWith("data:")) message.accept(line.substring(5).strip());
                        }
                        } finally { guard.interrupt(); }
                        if (cancelled.getAsBoolean()) throw new InterruptedException();
                        if (message.complete() || attempt == ATTEMPTS) return message;
                        Thread.sleep(1000L << attempt); // overloaded or cut off part-way: nothing was run yet, so ask again
                        continue;
                    }
                    int status = response.statusCode();
                    String error = String.join("\n", lines.toList());
                    boolean retry = status == 408 || status == 409 || status == 429 || status >= 500;
                    if (!retry || attempt == ATTEMPTS) throw failure(status, error);
                    long wait = response.headers().firstValue("retry-after").map(AnthropicApiBackend::seconds).orElse(1L << attempt);
                    Thread.sleep(Math.min(wait, 60) * 1000);
                }
            } catch (IOException | java.io.UncheckedIOException e) {
                if (cancelled.getAsBoolean()) throw new InterruptedException();
                if (attempt == ATTEMPTS) throw offline();
                Thread.sleep(1000L << attempt);
            }
        }
    }

    private HttpRequest.Builder base(String path) throws AiException {
        String key = apiKey.get();
        if (key == null || key.isBlank()) throw new AiException("No API key is set. Run /claude setup.");
        return HttpRequest.newBuilder(base.resolve(path)).header("x-api-key", key).header("anthropic-version", "2023-06-01");
    }

    static AiException failure(int status, String body) {
        String detail = "";
        try {
            detail = JsonParser.parseString(body).getAsJsonObject().getAsJsonObject("error").get("message").getAsString();
        } catch (RuntimeException ignored) { }
        return new AiException(switch (status) {
            case 401 -> "The API key was rejected. Run /claude setup to replace it.";
            case 403 -> "This API key is not allowed to do that. " + detail;
            case 429 -> "Rate limit reached. Wait a minute and try again.";
            case 529 -> "Claude is overloaded right now. Try again shortly.";
            default -> "The AI service returned error " + status + ". " + detail;
        });
    }

    /** After a mid-reply model fallback, the declined model's private blocks must not be sent back or executed. */
    static JsonArray echoable(JsonArray content) {
        int boundary = -1;
        for (int i = 0; i < content.size(); i++) if ("fallback".equals(type(content.get(i)))) boundary = i;
        if (boundary < 0) return content;
        JsonArray out = new JsonArray();
        for (int i = 0; i < content.size(); i++) {
            String type = type(content.get(i));
            if (i >= boundary || type.equals("text") || type.equals("fallback")) out.add(content.get(i));
        }
        return out;
    }

    private static String finalText(JsonArray content) {
        StringBuilder sb = new StringBuilder();
        for (JsonElement e : content) if ("text".equals(type(e))) sb.append(e.getAsJsonObject().get("text").getAsString());
        return sb.toString().strip();
    }

    private static AiException offline() { return new AiException("Could not reach the AI service. Check your internet connection."); }
    private static String type(JsonElement e) { return e.getAsJsonObject().get("type").getAsString(); }

    private static long seconds(String s) {
        try { return Long.parseLong(s); } catch (NumberFormatException e) { return 5; }
    }

    private static JsonArray text(String s) {
        JsonObject o = object("type", "text");
        o.addProperty("text", s);
        JsonArray a = new JsonArray();
        a.add(o);
        return a;
    }

    private static JsonObject message(String role, JsonArray content) {
        JsonObject o = object("role", role);
        o.add("content", content);
        return o;
    }

    private static JsonObject object(String key, String value) {
        JsonObject o = new JsonObject();
        o.addProperty(key, value);
        return o;
    }
}
