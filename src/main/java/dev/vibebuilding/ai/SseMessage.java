package dev.vibebuilding.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.util.HashMap;
import java.util.Map;

/** Reassembles one streamed Messages API response from its server-sent events. */
public final class SseMessage {
    private final JsonArray content = new JsonArray();
    private final Map<Integer, StringBuilder> toolJson = new HashMap<>();
    private String stopReason;
    private String error;
    private boolean finished;

    public void accept(String data) {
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

    /** Completed content. Tool input is only parsed here, so a half-received call can never run. */
    boolean complete() { return finished && error == null; }

    public JsonArray content() throws AiException {
        if (error != null) throw new AiException("The AI service reported an error: " + error);
        if (!finished) throw new AiException("The connection to the AI service closed early.");
        for (var e : toolJson.entrySet()) {
            JsonObject block = content.get(e.getKey()).getAsJsonObject();
            String json = e.getValue().toString();
            try {
                block.add("input", json.isBlank() ? new JsonObject() : JsonParser.parseString(json).getAsJsonObject());
            } catch (JsonParseException | IllegalStateException ex) {
                if ("tool_use".equals(stopReason)) throw new AiException("The AI service sent a malformed tool call.");
                block.add("input", new JsonObject());
            }
        }
        return content;
    }

    public String stopReason() { return stopReason == null ? "" : stopReason; }
}
