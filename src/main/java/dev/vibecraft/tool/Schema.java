package dev.vibecraft.tool;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.List;

/** Builds and enforces the small JSON Schema subset our tools use. Tool arguments are untrusted input. */
public final class Schema {
    private final JsonObject root = new JsonObject();
    private final JsonObject properties = new JsonObject();
    private final JsonArray required = new JsonArray();

    private Schema() {
        root.addProperty("type", "object");
        root.add("properties", properties);
        root.add("required", required);
        root.addProperty("additionalProperties", false);
    }

    public static Schema object() { return new Schema(); }

    public Schema req(String name, JsonObject type, String description) { required.add(name); return opt(name, type, description); }

    public Schema opt(String name, JsonObject type, String description) {
        JsonObject copy = type.deepCopy();
        if (!description.isEmpty()) copy.addProperty("description", description);
        properties.add(name, copy);
        return this;
    }

    public JsonObject build() { return root; }

    public static JsonObject string() { return type("string"); }
    public static JsonObject integer() { return type("integer"); }
    public static JsonObject bool() { return type("boolean"); }

    /** A number with decimals. */
    public static JsonObject number(double min, double max) {
        JsonObject o = type("number");
        o.addProperty("minimum", min);
        o.addProperty("maximum", max);
        return o;
    }

    /** An object whose fields are checked by whoever receives it, e.g. the arguments of another action. */
    public static JsonObject any() {
        JsonObject o = type("object");
        o.addProperty("additionalProperties", true);
        return o;
    }

    public static JsonObject integer(int min, int max) {
        JsonObject o = integer();
        o.addProperty("minimum", min);
        o.addProperty("maximum", max);
        return o;
    }

    public static JsonObject oneOf(String... values) {
        JsonObject o = string();
        JsonArray a = new JsonArray();
        List.of(values).forEach(a::add);
        o.add("enum", a);
        return o;
    }

    public static JsonObject pos() {
        JsonObject o = array(integer(), 3);
        o.addProperty("minItems", 3);
        return o;
    }

    public static JsonObject array(JsonObject items, int maxItems) {
        JsonObject o = type("array");
        o.add("items", items);
        o.addProperty("maxItems", maxItems);
        return o;
    }

    private static JsonObject type(String t) {
        JsonObject o = new JsonObject();
        o.addProperty("type", t);
        return o;
    }

    /** @throws ToolException naming the offending field */
    public static void validate(JsonObject schema, JsonElement value, String path) {
        String type = schema.get("type").getAsString();
        switch (type) {
            case "object" -> {
                if (value == null || !value.isJsonObject()) throw bad(path, "must be an object");
                if (!schema.has("properties")) return;
                JsonObject obj = value.getAsJsonObject();
                JsonObject props = schema.getAsJsonObject("properties");
                for (JsonElement r : schema.getAsJsonArray("required"))
                    if (!obj.has(r.getAsString()) || obj.get(r.getAsString()).isJsonNull()) throw bad(join(path, r.getAsString()), "is required");
                for (var e : obj.entrySet()) {
                    if (!props.has(e.getKey())) throw bad(join(path, e.getKey()), "is not a known argument; allowed: " + props.keySet());
                    validate(props.getAsJsonObject(e.getKey()), e.getValue(), join(path, e.getKey()));
                }
            }
            case "array" -> {
                if (value == null || !value.isJsonArray()) throw bad(path, "must be an array");
                JsonArray a = value.getAsJsonArray();
                if (schema.has("maxItems") && a.size() > schema.get("maxItems").getAsInt())
                    throw bad(path, "has " + a.size() + " items; the maximum is " + schema.get("maxItems").getAsInt());
                if (schema.has("minItems") && a.size() < schema.get("minItems").getAsInt())
                    throw bad(path, "needs at least " + schema.get("minItems").getAsInt() + " items");
                for (int i = 0; i < a.size(); i++) validate(schema.getAsJsonObject("items"), a.get(i), path + "[" + i + "]");
            }
            case "integer" -> {
                if (!isPrimitive(value) || !value.getAsJsonPrimitive().isNumber()) throw bad(path, "must be an integer");
                double d = value.getAsDouble();
                if (d != Math.rint(d) || Math.abs(d) > Integer.MAX_VALUE) throw bad(path, "must be an integer");
                if (schema.has("minimum") && d < schema.get("minimum").getAsInt() || schema.has("maximum") && d > schema.get("maximum").getAsInt())
                    throw bad(path, "must be between " + schema.get("minimum") + " and " + schema.get("maximum"));
            }
            case "number" -> {
                if (!isPrimitive(value) || !value.getAsJsonPrimitive().isNumber()) throw bad(path, "must be a number");
                double d = value.getAsDouble();
                if (!Double.isFinite(d) || d < schema.get("minimum").getAsDouble() || d > schema.get("maximum").getAsDouble()) throw bad(path, "must be between " + schema.get("minimum") + " and " + schema.get("maximum"));
            }
            case "boolean" -> { if (!isPrimitive(value) || !value.getAsJsonPrimitive().isBoolean()) throw bad(path, "must be true or false"); }
            case "string" -> {
                if (!isPrimitive(value) || !value.getAsJsonPrimitive().isString()) throw bad(path, "must be a string");
                if (schema.has("enum") && !schema.getAsJsonArray("enum").contains(new JsonPrimitive(value.getAsString())))
                    throw bad(path, "must be one of " + schema.get("enum"));
            }
            default -> throw new IllegalStateException("Unsupported schema type " + type);
        }
    }

    private static boolean isPrimitive(JsonElement e) { return e != null && e.isJsonPrimitive(); }
    private static String join(String path, String key) { return path.isEmpty() ? key : path + "." + key; }
    private static ToolException bad(String path, String problem) { return new ToolException("bad_input", "Invalid argument: " + (path.isEmpty() ? "input" : path) + " " + problem); }
}
