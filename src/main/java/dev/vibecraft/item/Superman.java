package dev.vibecraft.item;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Flying with the full armor. Double-tap space to hover; holding sprint flies where you look and smashes what is in the way.
 * Bare fists blast craters and launch creatures. The client moves the player and clears its own view of the path at once;
 * everything that really changes the world is decided here, on the server.
 */
public final class Superman {
    /** Blocks per tick: 180 blocks a second. The game itself refuses more than 10 blocks a tick. */
    public static final double TOP_SPEED = 9;
    private static final double REACH = 18;
    private static final int PUNCH_TICKS = 8;
    /** Server thread only. */
    private static final Map<Player, Integer> LAST_PUNCH = new WeakHashMap<>();

    private Superman() {}

    public static void register() {
        NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.LeftClickBlock e) -> {
            if (!punches(e.getEntity()) || e.getFace() == null) return;
            e.setCanceled(true); // on both sides, so the block is not also mined the normal way
            if (e.getEntity() instanceof ServerPlayer p && e.getAction() == PlayerInteractEvent.LeftClickBlock.Action.START && p.canInteractWithBlock(e.getPos(), 1)) crater(p, e.getPos(), e.getFace());
        });
        NeoForge.EVENT_BUS.addListener((AttackEntityEvent e) -> {
            if (!punches(e.getEntity()) || !(e.getTarget() instanceof LivingEntity target)) return;
            e.setCanceled(true);
            if (e.getEntity() instanceof ServerPlayer p) launch(p, target, p.getLookAngle());
        });
    }

    public static boolean ready(Player p) { return p.getAbilities().flying && !p.isSpectator() && !p.isPassenger() && VibeGear.wearsFullSet(p); }

    private static boolean punches(Player p) { return ready(p) && p.getMainHandItem().isEmpty(); }

    /** The blocks to clear so that the player can move this far. Empty when nothing solid is in the way, so skimming the ground leaves it alone. */
    public static Set<BlockPos> path(Player p, Vec3 motion) {
        Set<BlockPos> out = new LinkedHashSet<>();
        double length = motion.length();
        if (length < 0.01 || !p.mayBuild()) return out;
        Vec3 step = motion.scale(1 / length);
        for (double d = 0; d <= length + 1.5; d += 0.5) {
            AABB body = p.getBoundingBox().move(step.scale(d)).inflate(0.15, 0.05, 0.15);
            if (hits(p.level(), body, null)) sphere(p.level(), body.getCenter(), 2.2, out);
        }
        // The game moves along one axis after the other: y, then the longer of x and z. Those corners have to be free as well.
        boolean zFirst = Math.abs(motion.x) < Math.abs(motion.z);
        AABB body = p.getBoundingBox();
        for (Vec3 leg : List.of(new Vec3(0, motion.y, 0), zFirst ? new Vec3(0, 0, motion.z) : new Vec3(motion.x, 0, 0), zFirst ? new Vec3(motion.x, 0, 0) : new Vec3(0, 0, motion.z))) {
            hits(p.level(), body.expandTowards(leg).inflate(0.15, 0.05, 0.15), out);
            body = body.move(leg);
        }
        return out;
    }

    /** Whether something solid but breakable is in the box; with a set, all of it is added there. */
    private static boolean hits(Level level, AABB body, Set<BlockPos> all) {
        for (BlockPos q : BlockPos.betweenClosed(BlockPos.containing(body.minX, body.minY, body.minZ), BlockPos.containing(body.maxX, body.maxY, body.maxZ))) {
            BlockState s = level.getBlockState(q);
            if (!breakable(level, q, s)) continue;
            for (AABB part : s.getCollisionShape(level, q).toAabbs()) if (part.move(q).intersects(body)) {
                if (all == null) return true;
                all.add(q.immutable());
                break;
            }
        }
        return all != null && !all.isEmpty();
    }

    private static void sphere(Level level, Vec3 center, double radius, Set<BlockPos> out) {
        for (BlockPos q : BlockPos.betweenClosed(BlockPos.containing(center.subtract(radius, radius, radius)), BlockPos.containing(center.add(radius, radius, radius))))
            if (Vec3.atCenterOf(q).distanceToSqr(center) <= radius * radius && breakable(level, q, level.getBlockState(q))) out.add(q.immutable());
    }

    /** Everything solid, bedrock and barriers too. Of the unbreakable blocks only those one can walk through stay, such as portals. */
    private static boolean breakable(Level level, BlockPos pos, BlockState s) { return !s.isAir() && !s.liquid() && (s.getDestroySpeed(level, pos) >= 0 || !s.getCollisionShape(level, pos).isEmpty()); }

    /** Clears the path and throws monsters aside. Whatever the client asked for but may not have is sent back to it. */
    public static int smash(ServerPlayer p, SmashPayload request) {
        Vec3 motion = request.motion();
        double length = motion.length();
        boolean allowed = ready(p) && length <= TOP_SPEED * 1.1; // false for NaN too
        List<BlockPos> blocks = new ArrayList<>();
        for (BlockPos q : request.blocks()) {
            if (!q.closerToCenterThan(p.position(), REACH)) continue; // never touch, or load, anything far away
            if (allowed) blocks.add(q); else p.connection.send(new ClientboundBlockUpdatePacket(p.serverLevel(), q));
        }
        if (!allowed) return 0;
        int broken = destroy(p, blocks);
        if (broken > 0 && p.tickCount % 3 == 0) {
            p.serverLevel().playSound(null, p.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.7f, 1.1f + p.getRandom().nextFloat() * 0.3f);
            p.serverLevel().sendParticles(VibeMode.ENERGY, p.getX() + motion.x, p.getY() + 1 + motion.y, p.getZ() + motion.z, 4, 0.8, 0.8, 0.8, 0);
        }
        if (length > 1) for (LivingEntity e : p.serverLevel().getEntitiesOfClass(LivingEntity.class, p.getBoundingBox().expandTowards(motion).inflate(1), e -> e instanceof Enemy && e.isAlive()))
            launch(p, e, motion.normalize());
        return broken;
    }

    public static int crater(ServerPlayer p, BlockPos pos, Direction face) {
        if (!p.mayBuild() || !rested(p)) return 0;
        Vec3 center = Vec3.atCenterOf(pos.relative(face.getOpposite()));
        Set<BlockPos> blocks = new LinkedHashSet<>();
        sphere(p.level(), center, 3.3, blocks);
        p.serverLevel().sendParticles(VibeMode.ENERGY, center.x, center.y, center.z, 24, 1.6, 1.6, 1.6, 0);
        p.serverLevel().playSound(null, pos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.5f, 0.8f);
        return destroy(p, blocks);
    }

    public static void launch(ServerPlayer p, LivingEntity target, Vec3 direction) {
        if (VibeGear.wearsFullSet(target) || target instanceof Player other && !p.canHarmPlayer(other)) return;
        target.hurt(p.damageSources().playerAttack(p), 12);
        target.setDeltaMovement(direction.x * 3, Math.max(direction.y * 3, 0) + 0.8, direction.z * 3);
        target.hurtMarked = true;
        p.serverLevel().sendParticles(VibeMode.ENERGY, target.getX(), target.getY(0.5), target.getZ(), 10, 0.3, 0.5, 0.3, 0);
        p.serverLevel().playSound(null, target.blockPosition(), SoundEvents.MACE_SMASH_AIR, SoundSource.PLAYERS, 1, 0.9f);
    }

    private static boolean rested(ServerPlayer p) {
        Integer last = LAST_PUNCH.get(p);
        if (last != null && Math.abs(p.tickCount - last) < PUNCH_TICKS) return false; // holding the button hits every tick
        LAST_PUNCH.put(p, p.tickCount);
        return true;
    }

    /** Plain blocks turn to dust, or the ground would drown in items. Chests and machines drop themselves and what they hold. */
    private static int destroy(ServerPlayer p, Iterable<BlockPos> blocks) {
        ServerLevel level = p.serverLevel();
        int broken = 0;
        for (BlockPos q : blocks) {
            BlockState s = level.getBlockState(q);
            if (!breakable(level, q, s) || !level.mayInteract(p, q) || !p.mayBuild() || NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, q, s, p)).isCanceled()) {
                p.connection.send(new ClientboundBlockUpdatePacket(level, q));
                continue;
            }
            if (s.hasBlockEntity()) level.destroyBlock(q, true, p);
            else {
                if (broken % 8 == 0) level.levelEvent(2001, q, Block.getId(s)); // dust and sound of the block breaking
                level.setBlock(q, s.getFluidState().createLegacyBlock(), Block.UPDATE_ALL);
            }
            broken++;
        }
        return broken;
    }
}
