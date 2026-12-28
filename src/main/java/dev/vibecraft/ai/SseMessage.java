package dev.vibecraft.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Reassembles one streamed Messages API response from its server-sent events. */
final class SseMessage implements Http.Lines {
    private final JsonArray content = new JsonArray();
    private final Map<Integer, StringBuilder> toolJson = new HashMap<>();
    /** Calls whose input was not valid JSON. */
    final Set<String> malformed = new HashSet<>();
    private String stopReason;
    private String error;
    private boolean finished;

    @Override public void accept(String line) {
        String data = Http.data(line);
        if (data.isEmpty()) return;
        JsonObject event = JsonParser.parseString(data).getAsJsonObject();
        switch (event.get("type").getAsString()) {
            case "content_block_start" -> content.add(event.getAsJsonObject("content_block").deepCopy());
            case "content_block_delta" -> delta(event.get("index").getAsInt(), event.getAsJsonObject("delta"));
            case "message_delta" -> {
                var reason = event.getAsJsonObject("delta").get("stop_reason");
                if (reason != null && !reason.isJsonNull()) stopReason = reason.getAsString();
            }
            case "message_stop" -> finished = true;
            case "error" -> error = event.getAsJsonObject("error").get("message").getAsString();
            default -> { } // message_start, ping, content_block_stop, and event types added later
        }
    }

    private void delta(int index, JsonObject delta) {
        JsonObject block = content.get(index).getAsJsonObject();
        switch (delta.get("type").getAsString()) {
            case "text_delta" -> append(block, "text", delta);
            case "thinking_delta" -> append(block, "thinking", delta);
            case "signature_delta" -> append(block, "signature", delta);
            case "input_json_delta" -> toolJson.computeIfAbsent(index, i -> new StringBuilder()).append(delta.get("partial_json").getAsString());
            default -> { }
        }
    }

    private static void append(JsonObject block, String key, JsonObject delta) {
        String old = block.has(key) && !block.get(key).isJsonNull() ? block.get(key).getAsString() : "";
        block.addProperty(key, old + delta.get(key).getAsString());
    }

    @Override public boolean complete() { return finished && error == null; }

    /** Tool input is only parsed here, so a half-received call can never run. */
    public JsonArray content() throws AiException {
        if (error != null) throw new AiException("The AI service reported an error: " + error);
        if (!finished) throw new AiException("The connection to the AI service closed early.");
        for (var e : toolJson.entrySet()) {
            JsonObject block = content.get(e.getKey()).getAsJsonObject();
            String json = e.getValue().toString();
            try {
                block.add("input", json.isBlank() ? new JsonObject() : JsonParser.parseString(json).getAsJsonObject());
            } catch (JsonParseException | IllegalStateException ex) {
                malformed.add(block.get("id").getAsString());
                block.add("input", new JsonObject());
            }
        }
        return content;
    }

    public String stopReason() { return stopReason == null ? "" : stopReason; }
}
