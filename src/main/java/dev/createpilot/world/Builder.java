package dev.createpilot.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.createpilot.agent.AgentTask;
import dev.createpilot.tool.Json;
import dev.createpilot.tool.ToolException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.GameMasterBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Validates and performs block placement. Every block the AI places goes through here. */
public final class Builder {
    private Builder() {}

    /** Accepts "namespace:block" or "namespace:block[prop=value]". Block entity data is not accepted. */
    public static BlockState parse(String text) {
        if (text.indexOf('{') >= 0) throw new ToolException("Block data in {} is not supported: " + text);
        BlockState state;
        try {
            state = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), text, false).blockState();
        } catch (CommandSyntaxException e) {
            throw new ToolException("\"" + text + "\" is not available in this game: " + e.getRawMessage().getString() + ". Use search_blocks or get_block_details.");
        }
        if (state.getBlock() instanceof GameMasterBlock) throw new ToolException("Operator blocks such as " + text + " are not allowed.");
        return state;
    }

    /** Places everything, lets neighbours connect, then compares the world with what was asked for. */
    public static JsonObject place(AgentTask task, Map<BlockPos, BlockState> plan) throws InterruptedException {
        if (plan.size() > task.config.maxBlocksPerCall)
            throw new ToolException(plan.size() + " blocks in one step; the limit is " + task.config.maxBlocksPerCall + ". Split it up.");
        if (task.placed + plan.size() > task.config.maxBlocksPerTask)
            throw new ToolException("This would pass the limit of " + task.config.maxBlocksPerTask + " blocks for one request.");
        plan.keySet().forEach(task::checkBuild);
        confirmRemoval(task, plan);

        ServerLevel level = task.level;
        List<Runnable> jobs = new ArrayList<>(plan.size() * 2);
        plan.forEach((pos, state) -> jobs.add(() -> {
            if (level.getBlockState(pos) == state) return;
            task.history.record(pos);
            Clearable.tryClear(level.getBlockEntity(pos)); // replaced containers must not spill their contents
            level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }));
        plan.forEach((pos, state) -> jobs.add(() -> {
            BlockState now = level.getBlockState(pos);
            BlockState shaped = Block.updateFromNeighbourShapes(now, level, pos);
            if (shaped != now) level.setBlock(pos, shaped, Block.UPDATE_ALL);
            level.blockUpdated(pos, shaped.getBlock());
        }));
        task.inTicks(jobs);
        task.placed += plan.size();

        return task.onServer(() -> {
            int wrong = 0;
            JsonArray examples = new JsonArray();
            for (var e : plan.entrySet()) {
                BlockState now = level.getBlockState(e.getKey());
                if (now.is(e.getValue().getBlock())) continue;
                if (wrong++ < 10) examples.add(Json.object("pos", e.getKey(), "wanted", name(e.getValue()), "found", name(now)));
            }
            JsonObject r = Json.object("placed", plan.size() - wrong, "total_changed_by_this_request", task.history.size());
            if (wrong > 0) {
                r.addProperty("not_as_requested", wrong);
                r.add("examples", examples);
                r.addProperty("hint", "These broke or changed right away, usually because they lack support. Place the supporting block first or fix facing/face.");
            }
            return r;
        });
    }

    private static void confirmRemoval(AgentTask task, Map<BlockPos, BlockState> plan) throws InterruptedException {
        int limit = task.config.confirmRemovalAbove;
        if (limit <= 0 || plan.size() <= limit) return;
        int[] removed = {0};
        List<Runnable> count = new ArrayList<>(plan.size());
        plan.forEach((pos, state) -> count.add(() -> { if (state.isAir() && !task.level.getBlockState(pos).isAir()) removed[0]++; }));
        task.inTicks(count);
        if (removed[0] <= limit) return;
        String answer = task.ask("This step would remove " + removed[0] + " existing blocks. Type /claude confirm to allow it, or /claude cancel.");
        if (!"yes".equalsIgnoreCase(answer)) throw new ToolException("The player did not approve removing " + removed[0] + " blocks. Do not retry; use a smaller area.");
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

    public static <T extends Comparable<T>> String value(BlockState s, net.minecraft.world.level.block.state.properties.Property<T> p) { return p.getName(s.getValue(p)); }
}
