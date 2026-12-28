package dev.vibecreator.world;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the world looked like before one task touched it. Used only on the server thread. */
public final class BuildHistory {
    private record Before(BlockState state, CompoundTag blockEntity) {}

    private final ServerLevel level;
    private final Map<BlockPos, Before> before = new LinkedHashMap<>();
    private final List<UUID> entities = new ArrayList<>();
    private final List<Runnable> firstSteps = new ArrayList<>();
    private int commands;

    public BuildHistory(ServerLevel level) { this.level = level; }

    /** Remembers a position the first time it is about to change. */
    public void record(BlockPos pos) {
        if (before.containsKey(pos)) return;
        BlockEntity be = level.getBlockEntity(pos);
        before.put(pos.immutable(), new Before(level.getBlockState(pos), be == null ? null : be.saveWithFullMetadata(level.registryAccess())));
    }

    /** Commands cannot be taken back, but undo has to know that they were part of the request. */
    public void commandRan() { commands++; }
    public int commands() { return commands; }
    public int entities() { return entities.size(); }

    public void spawned(Entity entity) { entities.add(entity.getUUID()); }

    /** Registers work that must happen before blocks are restored, such as removing an assembled vehicle. */
    public void undoFirst(Runnable step) { firstSteps.add(step); }

    /** True when the position, or a direct neighbour, was changed. */
    public boolean changed(BlockPos pos) {
        for (BlockPos p : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) if (before.containsKey(p)) return true;
        return false;
    }

    public boolean contains(BlockPos pos) { return before.containsKey(pos); }

    public java.util.Set<net.minecraft.world.level.ChunkPos> chunks() {
        var out = new java.util.HashSet<net.minecraft.world.level.ChunkPos>();
        for (BlockPos p : before.keySet()) out.add(new net.minecraft.world.level.ChunkPos(p));
        return out;
    }

    public int size() { return before.size(); }
    public boolean isEmpty() { return before.isEmpty() && entities.isEmpty() && firstSteps.isEmpty(); }
    public ServerLevel level() { return level; }

    /** Removes entities and vehicles, then returns one small job per block to restore. */
    public List<Runnable> beginUndo() {
        while (!firstSteps.isEmpty()) firstSteps.removeFirst().run(); // a retry must not repeat finished steps
        for (UUID id : entities) {
            Entity e = level.getEntity(id);
            if (e != null) e.discard();
        }
        List<Runnable> jobs = new ArrayList<>(before.size());
        before.forEach((pos, old) -> jobs.add(() -> {
            Clearable.tryClear(level.getBlockEntity(pos));
            level.setBlock(pos, old.state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            if (old.blockEntity != null) {
                BlockEntity be = level.getBlockEntity(pos);
                if (be != null) {
                    be.loadWithComponents(old.blockEntity, level.registryAccess());
                    be.setChanged();
                }
            }
        }));
        return jobs;
    }
}
