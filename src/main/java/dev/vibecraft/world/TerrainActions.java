package dev.vibecraft.world;

import com.google.gson.JsonObject;
import dev.vibecraft.action.Action.Trait;
import dev.vibecraft.action.ActionRegistry;
import dev.vibecraft.action.Permission;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.Schema;
import dev.vibecraft.tool.ToolException;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Ground shapes, and the properties of blocks that are already there. */
public final class TerrainActions {
    private TerrainActions() {}

    public static void register(ActionRegistry actions) {
        ActionRegistry.Group build = actions.in("world", Permission.BUILD);
        build.add("shape_terrain", "Shapes the ground in a circle, with a soft edge: raise or lower it by 'amount', flatten it to the height of the center, or smooth it. Keeps the surface material. Trees and buildings are not moved, so clear them first.",
                Schema.object().req("center", Schema.pos(), "y matters only for flatten").req("radius", Schema.integer(2, 64), "").req("mode", Schema.oneOf("raise", "lower", "flatten", "smooth"), "").opt("amount", Schema.integer(1, 48), "For raise and lower, default 5"), TerrainActions::shape, Trait.NEEDS_PLAN, Trait.PREVIEW)
                .returns("how many blocks were placed");
        build.add("set_block_properties", "Changes properties of existing blocks without replacing them, e.g. {\"lit\": \"true\", \"facing\": \"east\"}. Contents stay.",
                Schema.object().req("at", Schema.array(Schema.pos(), 1024), "").req("properties", Schema.any(), "get_block_details lists them"), (t, a) -> t.onServer(() -> properties(t, a))).returns("{changed, state} with the state of the first block");
    }

    private static JsonObject shape(AgentTask t, JsonObject a) throws InterruptedException {
        BlockPos c = Json.pos(a, "center");
        int r = a.get("radius").getAsInt(), amount = Json.num(a, "amount", 5), n = 2 * r + 1;
        String mode = a.get("mode").getAsString();
        t.checkRead(new BoundingBox(c.getX() - r, c.getY(), c.getZ() - r, c.getX() + r, c.getY(), c.getZ() + r));
        int[][] ground = new int[n][n];
        BlockState[][] top = new BlockState[n][n], below = new BlockState[n][n];
        List<Runnable> jobs = new ArrayList<>();
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) {
            int x = c.getX() - r + i, z = c.getZ() - r + j, fi = i, fj = j;
            jobs.add(() -> {
                int y = t.level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - 1;
                ground[fi][fj] = y;
                top[fi][fj] = t.level.getBlockState(new BlockPos(x, y, z));
                below[fi][fj] = t.level.getBlockState(new BlockPos(x, y - 1, z));
            });
        }
        t.inTicks(jobs);
        Map<BlockPos, BlockState> plan = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) {
            double d = Math.hypot(i - r, j - r) / r;
            if (d > 1 || top[i][j].isAir()) continue;
            double soft = 0.5 + 0.5 * Math.cos(Math.PI * d);
            int from = ground[i][j], to = switch (mode) {
                case "raise" -> from + (int) Math.round(amount * soft);
                case "lower" -> from - (int) Math.round(amount * soft);
                case "flatten" -> (int) Math.round(from + (c.getY() - from) * Math.min(1, (1 - d) * 3));
                default -> (int) Math.round(from + (average(ground, i, j) - from) * soft);
            };
            int x = c.getX() - r + i, z = c.getZ() - r + j;
            to = Math.clamp(to, t.level.getMinBuildHeight() + 1, t.level.getMaxBuildHeight() - 1);
            if (to == from) continue;
            BlockState fill = below[i][j].isAir() ? top[i][j] : below[i][j];
            for (int y = from; y < to; y++) plan.put(new BlockPos(x, y, z), fill);
            for (int y = from; y > to; y--) plan.put(new BlockPos(x, y, z), Builder.air());
            plan.put(new BlockPos(x, to, z), top[i][j]);
        }
        if (plan.isEmpty()) throw new ToolException("The ground already has this shape.");
        return Builder.place(t, plan);
    }

    private static double average(int[][] h, int i, int j) {
        double sum = 0;
        int count = 0;
        for (int a = Math.max(0, i - 2); a <= Math.min(h.length - 1, i + 2); a++) for (int b = Math.max(0, j - 2); b <= Math.min(h.length - 1, j + 2); b++) { sum += h[a][b]; count++; }
        return sum / count;
    }

    private static JsonObject properties(AgentTask t, JsonObject a) {
        Map<BlockPos, BlockState> plan = new LinkedHashMap<>();
        for (var e : a.getAsJsonArray("at")) { // all or nothing
            BlockPos p = Json.pos(e);
            t.checkBuild(p);
            BlockState s = t.level.getBlockState(p);
            for (var x : a.getAsJsonObject("properties").entrySet()) {
                var property = s.getBlock().getStateDefinition().getProperty(x.getKey());
                if (property == null) throw new ToolException("bad_input", Builder.name(s) + " at " + p.toShortString() + " has no property " + x.getKey() + ".");
                s = with(s, property, x.getValue().getAsString());
            }
            plan.put(p, s);
        }
        plan.forEach((p, s) -> { t.history.record(p); t.level.setBlockAndUpdate(p, s); });
        t.placed += plan.size();
        return Json.object("changed", plan.size(), "state", plan.isEmpty() ? null : Builder.name(t.level.getBlockState(plan.keySet().iterator().next())));
    }

    private static <T extends Comparable<T>> BlockState with(BlockState s, net.minecraft.world.level.block.state.properties.Property<T> p, String value) {
        return s.setValue(p, p.getValue(value).orElseThrow(() -> new ToolException("bad_input", p.getName() + " cannot be " + value + ".")));
    }
}
