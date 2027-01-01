package dev.vibecraft.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.vibecraft.agent.AgentTask;
import dev.vibecraft.tool.Json;
import dev.vibecraft.tool.ToolException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Validates and performs block placement. Every block the AI places goes through here. */
public final class Builder {
    private static final int EFFECTS_PER_TICK = 3, MAX_EXAMPLES = 10;

    private Builder() {}

    /** Accepts "namespace:block" or "namespace:block[prop=value]". Block entity data is not accepted. */
    public static BlockState parse(String text) {
        if (text.indexOf('{') >= 0) throw new ToolException("Block data in {} is not supported here; use setblock in run_commands: " + text);
        BlockState state;
        try {
            state = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), text, false).blockState();
        } catch (CommandSyntaxException e) {
            throw new ToolException("\"" + text + "\" is not available in this game: " + e.getRawMessage().getString() + ". Use search_blocks or get_block_details.");
        }
        return state;
    }

    /** Places everything, lets neighbours connect, then compares the world with what was asked for. */
    public static JsonObject place(AgentTask task, Map<BlockPos, BlockState> plan) throws InterruptedException {
        if (plan.size() > task.config.maxBlocksPerCall)
            throw new ToolException(plan.size() + " blocks in one step; the limit is " + task.config.maxBlocksPerCall + ". Split it up.");
        if (task.placed + plan.size() > task.config.maxBlocksPerTask)
            throw new ToolException("This would pass the limit of " + task.config.maxBlocksPerTask + " blocks for one request.");
        plan.keySet().forEach(task::checkBuild);
        if (task.preview) return preview(task, plan);
        confirmRemoval(task, plan);

        ServerLevel level = task.level;
        List<Map.Entry<BlockPos, BlockState>> order = order(task, plan);
        int ticks = ticks(task.config.buildSpeed, order.size());
        int pace = ticks == 1 ? Integer.MAX_VALUE : (order.size() + ticks - 1) / ticks, effectEvery = Math.max(1, pace / EFFECTS_PER_TICK);
        List<Runnable> placing = new ArrayList<>(order.size()), connecting = new ArrayList<>(plan.size());
        for (var entry : order) placing.add(() -> {
            BlockPos pos = entry.getKey();
            BlockState state = entry.getValue();
            task.cursor = pos;
            int n = ++task.stepDone;
            if (level.getBlockState(pos) == state) return;
            if (ticks > 1 && n % effectEvery == 0) effect(level, pos, state.isAir() ? level.getBlockState(pos) : state, !state.isAir());
            task.history.record(pos);
            Clearable.tryClear(level.getBlockEntity(pos)); // replaced containers must not spill their contents
            level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        });
        for (BlockPos pos : plan.keySet()) connecting.add(() -> {
            BlockState now = level.getBlockState(pos), shaped = Block.updateFromNeighbourShapes(now, level, pos);
            if (shaped != now) level.setBlock(pos, shaped, Block.UPDATE_ALL);
            level.blockUpdated(pos, shaped.getBlock());
        });
        task.stepDone = 0;
        task.stepTotal = order.size();
        try {
            task.inTicks(placing, pace);
            task.inTicks(connecting);
        } finally { task.stepTotal = 0; }
        task.placed += plan.size();
        return task.onServer(() -> compare(task, plan));
    }

    /** Bottom up and from the middle outwards; clearing goes first, and from the top down. */
    private static List<Map.Entry<BlockPos, BlockState>> order(AgentTask task, Map<BlockPos, BlockState> plan) {
        BlockPos middle = BoundingBox.encapsulatingPositions(plan.keySet()).orElse(new BoundingBox(task.origin)).getCenter();
        List<Map.Entry<BlockPos, BlockState>> order = new ArrayList<>(plan.entrySet());
        order.sort(Comparator.<Map.Entry<BlockPos, BlockState>>comparingInt(e -> e.getValue().isAir() ? -100_000 - e.getKey().getY() : e.getKey().getY())
                .thenComparingDouble(e -> Mth.lengthSquared(e.getKey().getX() - middle.getX(), (double) e.getKey().getZ() - middle.getZ())));
        return order;
    }

    /** Over how many ticks a step is spread, so that it can be watched. The time limit per tick may stretch it. */
    private static int ticks(String speed, int blocks) {
        return switch (speed) {
            case "instant" -> 1;
            case "cinematic" -> Math.min(240, 12 + blocks / 2);
            default -> Math.min(40, 5 + blocks / 8);
        };
    }

    private static JsonObject compare(AgentTask task, Map<BlockPos, BlockState> plan) {
        int wrong = 0;
        JsonArray examples = new JsonArray();
        for (var e : plan.entrySet()) {
            BlockState now = task.level.getBlockState(e.getKey());
            if (now.is(e.getValue().getBlock())) continue;
            if (wrong++ < MAX_EXAMPLES) examples.add(Json.object("pos", e.getKey(), "wanted", name(e.getValue()), "found", name(now)));
        }
        JsonObject r = Json.object("placed", plan.size() - wrong, "total_changed_by_this_request", task.history.size());
        if (wrong > 0) {
            r.addProperty("not_as_requested", wrong);
            r.add("examples", examples);
            r.addProperty("hint", "These broke or changed right away, usually because they lack support. Place the supporting block first or fix facing/face.");
        }
        return r;
    }

    private static void effect(ServerLevel level, BlockPos pos, BlockState state, boolean placed) {
        if (state.isAir()) return;
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 6, 0.35, 0.35, 0.35, 0.05);
        if (placed) level.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, 1, 0.3, 0.1, 0.3, 0.02);
        SoundType sound = state.getSoundType();
        level.playSound(null, pos, placed ? sound.getPlaceSound() : sound.getBreakSound(), SoundSource.BLOCKS, 0.45f, sound.getPitch() * (0.85f + level.random.nextFloat() * 0.3f));
    }

    /** What the plan would do, without doing it. */
    private static JsonObject preview(AgentTask task, Map<BlockPos, BlockState> plan) throws InterruptedException {
        Map<String, Integer> lost = new TreeMap<>(), added = new TreeMap<>();
        int[] changed = {0};
        List<Runnable> jobs = new ArrayList<>(plan.size());
        plan.forEach((pos, state) -> jobs.add(() -> {
            BlockState now = task.level.getBlockState(pos);
            if (now == state) return;
            changed[0]++;
            if (!now.isAir()) lost.merge(BuiltInRegistries.BLOCK.getKey(now.getBlock()).toString(), 1, Integer::sum);
            if (!state.isAir()) added.merge(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(), 1, Integer::sum);
        }));
        task.inTicks(jobs);
        var box = BoundingBox.encapsulatingPositions(plan.keySet());
        return Json.object("preview", true, "positions", plan.size(), "would_change", changed[0], "existing_blocks_lost", WorldTools.counts(lost), "blocks_added", WorldTools.counts(added),
                "from", box.map(b -> new BlockPos(b.minX(), b.minY(), b.minZ())).orElse(null), "to", box.map(b -> new BlockPos(b.maxX(), b.maxY(), b.maxZ())).orElse(null));
    }

    /** Counts existing blocks that are not this request's own work, whether they become air or something else. */
    private static void confirmRemoval(AgentTask task, Map<BlockPos, BlockState> plan) throws InterruptedException {
        int[] lost = {0};
        List<Runnable> count = new ArrayList<>(plan.size());
        plan.forEach((pos, state) -> count.add(() -> {
            BlockState now = task.level.getBlockState(pos);
            if (!now.isAir() && now != state && !task.history.contains(pos)) lost[0]++;
        }));
        task.inTicks(count);
        task.confirmDestruction(lost[0]);
    }

    public static BlockState air() { return Blocks.AIR.defaultBlockState(); }

    /** "minecraft:oak_stairs[facing=north,...]" with only non-default properties. */
    public static String name(BlockState state) {
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        BlockState def = state.getBlock().defaultBlockState();
        List<String> props = new ArrayList<>();
        for (var p : state.getProperties()) if (!state.getValue(p).equals(def.getValue(p))) props.add(p.getName() + "=" + value(state, p));
        return props.isEmpty() ? id : id + "[" + String.join(",", props) + "]";
    }

    public static <T extends Comparable<T>> String value(BlockState s, Property<T> p) { return p.getName(s.getValue(p)); }
}
