package dev.vibecraft.item;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Breaks many blocks for a player as if they broke each one: events, drops and protection by other mods included. Large jobs spread over ticks. */
public final class AreaWork {
    private record Job(ServerPlayer player, Item tool, boolean collect, Iterator<BlockPos> left) {}
    private static final Deque<Job> JOBS = new ArrayDeque<>();
    /** True while blocks are broken here: destroyBlock fires the break event again for each. */
    static boolean working;

    private AreaWork() {}

    static void register() {
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> tick());
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> JOBS.clear());
    }

    static void start(ServerPlayer p, Collection<BlockPos> blocks, boolean collect) {
        if (blocks.isEmpty()) return;
        JOBS.add(new Job(p, p.getMainHandItem().getItem(), collect, List.copyOf(blocks).iterator()));
        if (blocks.size() <= 125) tick(); // small jobs feel instant
    }

    private static void tick() {
        int budget = GearPolicy.get().blocksPerTick;
        long end = System.nanoTime() + 15_000_000;
        while (!JOBS.isEmpty() && budget > 0 && System.nanoTime() < end) {
            Job j = JOBS.peek();
            if (!j.left.hasNext() || j.player.isRemoved() || !j.player.getMainHandItem().is(j.tool)) { JOBS.poll(); continue; }
            BlockPos pos = j.left.next();
            budget--;
            var level = j.player.serverLevel();
            if (!level.isLoaded(pos)) continue;
            if (GearPolicy.get().mayTake(level, pos, level.getBlockState(pos))) {
                working = true;
                try { j.player.gameMode.destroyBlock(pos); } finally { working = false; }
            }
            if (j.collect) collect(j.player, new AABB(pos).inflate(1.2));
        }
    }

    /** Brings dropped items to the player at once. */
    static void collect(ServerPlayer p, AABB box) {
        for (ItemEntity i : p.serverLevel().getEntitiesOfClass(ItemEntity.class, box, i -> i.isAlive() && i.tickCount < 200)) { i.setNoPickUpDelay(); i.playerTouch(p); }
        for (ExperienceOrb o : p.serverLevel().getEntitiesOfClass(ExperienceOrb.class, box)) o.teleportTo(p.getX(), p.getY(), p.getZ());
    }

    static void collectFar(ServerPlayer p, double range) {
        for (ItemEntity i : p.serverLevel().getEntitiesOfClass(ItemEntity.class, p.getBoundingBox().inflate(range))) { i.setNoPickUpDelay(); i.playerTouch(p); }
        for (ExperienceOrb o : p.serverLevel().getEntitiesOfClass(ExperienceOrb.class, p.getBoundingBox().inflate(range))) o.teleportTo(p.getX(), p.getY(), p.getZ());
    }

    static Direction face(ServerPlayer p) { return p.pick(p.blockInteractionRange() + 2, 1, false) instanceof BlockHitResult hit ? hit.getDirection() : Direction.orderedByNearest(p)[0].getOpposite(); }

    /** A flat square around the block, facing the player; "5x5x5" style names dig a cube away from the player instead. */
    static List<BlockPos> square(BlockPos pos, Direction face, String size, Predicate<BlockPos> take) {
        int n = size.charAt(0) - '0', r = n / 2, deep = size.length() > 3 ? n : 1;
        if (n < 2 || n > 9) return List.of();
        List<BlockPos> out = new ArrayList<>();
        for (int d = 0; d < deep; d++) {
            BlockPos c = pos.relative(face.getOpposite(), d);
            for (BlockPos b : BlockPos.betweenClosed(c.offset(-r, -r, -r), c.offset(r, r, r)))
                if (b.get(face.getAxis()) == c.get(face.getAxis()) && !b.equals(pos) && take.test(b)) out.add(b.immutable());
        }
        return out;
    }

    /** Connected blocks that match, nearest first, diagonals included. */
    static List<BlockPos> connected(BlockPos from, int limit, int radius, Predicate<BlockPos> match) {
        List<BlockPos> out = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>(Set.of(from));
        Deque<BlockPos> open = new ArrayDeque<>(List.of(from));
        while (!open.isEmpty() && out.size() < limit) {
            BlockPos at = open.poll();
            for (BlockPos n : BlockPos.betweenClosed(at.offset(-1, -1, -1), at.offset(1, 1, 1))) {
                if (out.size() >= limit || Math.max(Math.abs(n.getY() - from.getY()), Math.max(Math.abs(n.getX() - from.getX()), Math.abs(n.getZ() - from.getZ()))) > radius || seen.contains(n) || !match.test(n)) continue;
                BlockPos b = n.immutable();
                seen.add(b);
                out.add(b);
                open.add(b);
            }
        }
        return out;
    }
}
