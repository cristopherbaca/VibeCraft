package dev.vibebuilding.tool;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.Collection;

/** Small helpers for reading tool arguments and writing results. */
public final class Json {
    private Json() {}

    public static BlockPos pos(JsonObject o, String key) { return pos(o.get(key)); }

    public static BlockPos pos(JsonElement e) {
        JsonArray a = e.getAsJsonArray();
        return new BlockPos(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt());
    }

    public static BoundingBox box(JsonObject o) { return BoundingBox.fromCorners(pos(o, "from"), pos(o, "to")); }
    public static long volume(BoundingBox b) {
        double v = ((double) b.maxX() - b.minX() + 1) * ((double) b.maxY() - b.minY() + 1) * ((double) b.maxZ() - b.minZ() + 1);
        return (long) Math.min(v, Long.MAX_VALUE); // int spans would overflow for absurd boxes
    }

    public static String str(JsonObject o, String key, String fallback) { return o.has(key) ? o.get(key).getAsString() : fallback; }
    public static int num(JsonObject o, String key, int fallback) { return o.has(key) ? o.get(key).getAsInt() : fallback; }
    public static boolean flag(JsonObject o, String key) { return o.has(key) && o.get(key).getAsBoolean(); }

    public static JsonArray pos(BlockPos p) {
        JsonArray a = new JsonArray();
        a.add(p.getX());
        a.add(p.getY());
        a.add(p.getZ());
        return a;
    }

    public static JsonArray strings(Collection<String> values) {
        JsonArray a = new JsonArray();
        values.forEach(a::add);
        return a;
    }

    /** object("a", 1, "b", "text", "c", jsonElement); null values are skipped. */
    public static JsonObject object(Object... pairs) {
        JsonObject o = new JsonObject();
        for (int i = 0; i < pairs.length; i += 2) {
            Object v = pairs[i + 1];
            if (v == null) continue;
            o.add((String) pairs[i], switch (v) {
                case JsonElement e -> e;
                case Double d -> new JsonPrimitive(Math.round(d * 1000) / 1000.0);
                case Float f -> new JsonPrimitive(Math.round(f * 1000) / 1000.0);
                case Number n -> new JsonPrimitive(n);
                case Boolean b -> new JsonPrimitive(b);
                case BlockPos p -> pos(p);
                default -> new JsonPrimitive(v.toString());
            });
        }
        return o;
    }
}
