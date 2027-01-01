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
            case "object" -> validateObject(schema, value, path);
            case "array" -> validateArray(schema, value, path);
            case "integer", "number" -> validateNumber(schema, value, path, type.equals("integer"));
            case "boolean" -> { if (!isPrimitive(value) || !value.getAsJsonPrimitive().isBoolean()) throw bad(path, "must be true or false"); }
            case "string" -> {
                if (!isPrimitive(value) || !value.getAsJsonPrimitive().isString()) throw bad(path, "must be a string");
                if (schema.has("enum") && !schema.getAsJsonArray("enum").contains(new JsonPrimitive(value.getAsString()))) throw bad(path, "must be one of " + schema.get("enum"));
            }
            default -> throw new IllegalStateException("Unsupported schema type " + type);
        }
    }

    private static void validateObject(JsonObject schema, JsonElement value, String path) {
        if (value == null || !value.isJsonObject()) throw bad(path, "must be an object");
        if (!schema.has("properties")) return;
        JsonObject object = value.getAsJsonObject(), known = schema.getAsJsonObject("properties");
        for (JsonElement e : schema.getAsJsonArray("required")) {
            String name = e.getAsString();
            if (!object.has(name) || object.get(name).isJsonNull()) throw bad(join(path, name), "is required");
        }
        for (var e : object.entrySet()) {
            if (!known.has(e.getKey())) throw bad(join(path, e.getKey()), "is not a known argument; allowed: " + known.keySet());
            validate(known.getAsJsonObject(e.getKey()), e.getValue(), join(path, e.getKey()));
        }
    }

    private static void validateArray(JsonObject schema, JsonElement value, String path) {
        if (value == null || !value.isJsonArray()) throw bad(path, "must be an array");
        JsonArray array = value.getAsJsonArray();
        if (schema.has("maxItems") && array.size() > schema.get("maxItems").getAsInt()) throw bad(path, "has " + array.size() + " items; the maximum is " + schema.get("maxItems"));
        if (schema.has("minItems") && array.size() < schema.get("minItems").getAsInt()) throw bad(path, "needs at least " + schema.get("minItems") + " items");
        for (int i = 0; i < array.size(); i++) validate(schema.getAsJsonObject("items"), array.get(i), path + "[" + i + "]");
    }

    private static void validateNumber(JsonObject schema, JsonElement value, String path, boolean whole) {
        String problem = whole ? "must be an integer" : "must be a number";
        if (!isPrimitive(value) || !value.getAsJsonPrimitive().isNumber()) throw bad(path, problem);
        double d = value.getAsDouble();
        if (!Double.isFinite(d) || whole && (d != Math.rint(d) || Math.abs(d) > Integer.MAX_VALUE)) throw bad(path, problem);
        if (schema.has("minimum") && d < schema.get("minimum").getAsDouble() || schema.has("maximum") && d > schema.get("maximum").getAsDouble())
            throw bad(path, "must be between " + schema.get("minimum") + " and " + schema.get("maximum"));
    }

    private static boolean isPrimitive(JsonElement e) { return e != null && e.isJsonPrimitive(); }
    private static String join(String path, String key) { return path.isEmpty() ? key : path + "." + key; }
    private static ToolException bad(String path, String problem) { return new ToolException("bad_input", "Invalid argument: " + (path.isEmpty() ? "input" : path) + " " + problem); }
}
