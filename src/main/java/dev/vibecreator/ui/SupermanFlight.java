package dev.vibecreator.ui;

import dev.vibecreator.item.SmashPayload;
import dev.vibecreator.item.Superman;
import dev.vibecreator.item.VibeCreatorGear;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Client side of the Superman flight: speed, direction, and how flying players look. */
public final class SupermanFlight {
    private static final double START = 0.6, PER_TICK = 0.12, UNLOADED = 0.8;
    /** How far each player leans into the flying pose: before and after the last tick, 0 to 1. */
    private static final Map<Integer, float[]> LEAN = new HashMap<>();
    private static double speed;

    private SupermanFlight() {}

    static void init() {
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Pre e) -> { if (e.getEntity() instanceof LocalPlayer p && p == Minecraft.getInstance().player) fly(p); });
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> lean());
        NeoForge.EVENT_BUS.addListener((ComputeFovModifierEvent e) -> { if (e.getPlayer() == Minecraft.getInstance().player) e.setNewFovModifier(e.getNewFovModifier() * (float) (1 + 0.25 * speed / Superman.TOP_SPEED)); });
    }

    static void reset() { speed = 0; LEAN.clear(); }

    public static double speed() { return speed; }

    private static void fly(LocalPlayer p) {
        Minecraft mc = Minecraft.getInstance();
        if (!Superman.ready(p)) { speed = 0; return; }
        if (!mc.options.keySprint.isDown() || p.input.forwardImpulse <= 0 || !p.connection.hasChannel(SmashPayload.TYPE)) {
            if (speed == 0) return;
            // Brake hard: gliding on would hit walls that are no longer smashed.
            speed = speed < START ? 0 : speed * 0.5;
            p.setDeltaMovement(p.getDeltaMovement().scale(0.5));
            return;
        }
        if (speed == 0) p.playSound(SoundEvents.FIREWORK_ROCKET_LAUNCH, 1, 0.7f);
        Vec3 look = p.getLookAngle();
        double top = loaded(p, look.scale(32)) ? Superman.TOP_SPEED : UNLOADED, before = speed;
        speed = speed > top ? Math.max(top, speed - 0.6) : Math.min(top, Math.max(START, speed + PER_TICK));
        if (before < Superman.TOP_SPEED && speed == Superman.TOP_SPEED) p.playSound(SoundEvents.WARDEN_SONIC_BOOM, 0.5f, 1.5f);
        Vec3 motion = look.scale(speed);
        var blocks = Superman.path(p, motion);
        // Clear our own copy now, or we would bump into blocks the server is about to remove.
        for (var q : blocks) p.level().setBlock(q, p.level().getFluidState(q).createLegacyBlock(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        PacketDistributor.sendToServer(new SmashPayload(motion, new ArrayList<>(blocks).subList(0, Math.min(blocks.size(), 2048))));
        p.setDeltaMovement(motion);
    }

    /** The world may still be loading in front of a fast player. */
    private static boolean loaded(LocalPlayer p, Vec3 ahead) {
        for (double part : new double[]{0.5, 1}) {
            Vec3 at = p.position().add(ahead.scale(part));
            if (p.level().getChunkSource().getChunk(Mth.floor(at.x) >> 4, Mth.floor(at.z) >> 4, ChunkStatus.FULL, false) == null) return false;
        }
        return true;
    }

    private static void lean() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        List<Integer> seen = new ArrayList<>();
        for (Player p : mc.level.players()) {
            // Others do not tell us that they fly, but nobody else sprints this fast in the armor.
            boolean fast = p == mc.player ? speed >= START : p.isSprinting() && VibeCreatorGear.wearsFullSet(p) && p.position().distanceToSqr(p.xOld, p.yOld, p.zOld) > 0.64;
            float[] l = LEAN.computeIfAbsent(p.getId(), id -> new float[2]);
            l[0] = l[1];
            l[1] = Mth.clamp(l[1] + (fast ? 0.15f : -0.15f), 0, 1);
            seen.add(p.getId());
        }
        LEAN.keySet().retainAll(seen);
    }

    /** 0 upright, 1 stretched out in flight. Used by the mixins that pose the player. */
    public static float lean(Player p, float partial) {
        float[] l = LEAN.get(p.getId());
        if (l == null || l[0] == 0 && l[1] == 0) return 0;
        float x = Mth.lerp(partial, l[0], l[1]);
        return x * x * (3 - 2 * x);
    }
}
