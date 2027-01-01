package dev.vibecraft.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Small JSON helpers for the adapters. */
final class Wire {
    private Wire() {}

    /** @param pairs name, value, name, value... Values may be text, numbers, booleans or JSON. */
    static JsonObject obj(Object... pairs) {
        JsonObject o = new JsonObject();
        for (int i = 0; i < pairs.length; i += 2) {
            String k = (String) pairs[i];
            switch (pairs[i + 1]) {
                case JsonElement e -> o.add(k, e);
                case Number n -> o.addProperty(k, n);
                case Boolean b -> o.addProperty(k, b);
                default -> o.addProperty(k, pairs[i + 1].toString());
            }
        }
        return o;
    }

    static JsonArray array(JsonElement... items) {
        JsonArray a = new JsonArray();
        for (JsonElement e : items) a.add(e);
        return a;
    }

    /** Empty when missing, null or not text. */
    static String str(JsonObject o, String key) { return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : ""; }
    static JsonObject child(JsonObject o, String key) { return o != null && o.has(key) && o.get(key).isJsonObject() ? o.getAsJsonObject(key) : new JsonObject(); }
    static JsonArray list(JsonObject o, String key) { return o != null && o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray(); }
    static Integer num(JsonObject o, String key) { return o != null && o.has(key) && o.get(key).isJsonPrimitive() && o.getAsJsonPrimitive(key).isNumber() ? Integer.valueOf(o.get(key).getAsInt()) : null; }
    static Boolean bool(JsonObject o, String key) { return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? Boolean.valueOf(o.get(key).getAsBoolean()) : null; }

    /** What the model reads about a tool result. */
    static String content(ToolRunner.Result r) { return (r.error() ? "Error: " : "") + r.text(); }

    /** For services that know only these three levels. */
    static String effort(AiBackend.Request r) { return r.effort().matches("low|medium") ? r.effort() : "high"; }

    static AiException declined() { return new AiException("The model declined this request. Try rephrasing it."); }

    /** Tool definitions as {type: function, function: {...}}, the form most services share. */
    static JsonArray functions(JsonArray tools) {
        JsonArray out = new JsonArray();
        for (JsonElement e : tools) {
            JsonObject t = e.getAsJsonObject();
            out.add(obj("type", "function", "function", obj("name", str(t, "name"), "description", str(t, "description"), "parameters", child(t, "input_schema"))));
        }
        return out;
    }

    /** Shortens the oldest tool results when a conversation outgrows a small local model, instead of letting the server cut off its start. */
    static void trim(JsonArray messages, int contextTokens) {
        long size = 0, limit = contextTokens * 3L * 3 / 4; // about three characters per token in JSON, with room for the answer
        for (JsonElement e : messages) size += e.toString().length();
        for (int i = 0; i < messages.size() - 4 && size > limit; i++) {
            JsonObject m = messages.get(i).getAsJsonObject();
            boolean result = "tool".equals(str(m, "role")) || "user".equals(str(m, "role")) && str(m, "content").startsWith("Result of ");
            int length = str(m, "content").length();
            if (!result || length < 200) continue;
            m.addProperty("content", str(m, "content").substring(0, 100) + "... (older result shortened; ask again if you need it)");
            size -= length - 160;
        }
    }
}
