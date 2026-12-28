package dev.vibebuilding.ui;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Areas marked with the Blueprint Tablet, one per player. Server thread only. */
public final class Selections {
    public record Area(ResourceKey<Level> dimension, BlockPos a, BlockPos b) {
        public boolean complete() { return b != null; }
        public BlockPos min() { return BlockPos.min(a, b == null ? a : b); }
        public BlockPos max() { return BlockPos.max(a, b == null ? a : b); }
    }

    private static final Map<UUID, Area> AREAS = new HashMap<>();

    private Selections() {}

    public static void click(ServerPlayer p, BlockPos pos) {
        Area old = AREAS.get(p.getUUID());
        boolean second = old != null && !old.complete() && old.dimension.equals(p.level().dimension());
        Area now = new Area(p.level().dimension(), second ? old.a : pos.immutable(), second ? pos.immutable() : null);
        AREAS.put(p.getUUID(), now);
        BlockPos size = now.max().subtract(now.min()).offset(1, 1, 1);
        p.displayClientMessage(second ? Component.translatable("message.vibebuilding.area", size.getX(), size.getY(), size.getZ()) : Component.translatable("message.vibebuilding.corner"), true);
        p.level().playSound(null, pos, second ? SoundEvents.PLAYER_LEVELUP : SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.4f, second ? 1.6f : 1);
        send(p, new BuildPayload(BuildPayload.SELECTION, now.min(), now.max(), now.max(), 0, 0));
    }

    public static void clear(ServerPlayer p) {
        AREAS.remove(p.getUUID());
        p.displayClientMessage(Component.translatable("message.vibebuilding.cleared"), true);
        send(p, new BuildPayload(BuildPayload.NO_SELECTION, BlockPos.ZERO, BlockPos.ZERO, BlockPos.ZERO, 0, 0));
    }

    /** The finished area in the player's dimension, or null. */
    public static Area of(ServerPlayer p) {
        Area a = AREAS.get(p.getUUID());
        return a != null && a.complete() && a.dimension.equals(p.level().dimension()) ? a : null;
    }

    public static void reset() { AREAS.clear(); }

    public static void send(ServerPlayer p, BuildPayload payload) {
        // Machines act through fake players, which have no connection.
        if (!(p instanceof net.neoforged.neoforge.common.util.FakePlayer) && p.connection.hasChannel(BuildPayload.TYPE)) PacketDistributor.sendToPlayer(p, payload);
    }
}
