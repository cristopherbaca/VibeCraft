package dev.vibebuilding.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.util.ArrayDeque;

/** Shows the building happening: the site's outline, a little drone that beams blocks into place, and progress on screen. */
public final class BuildOverlay {
    private record Placed(BlockPos pos, long at) {}

    private static BuildPayload site, selection;
    private static Vec3 drone;
    private static final ArrayDeque<Placed> RECENT = new ArrayDeque<>();

    private BuildOverlay() {}

    static void receive(BuildPayload p) {
        switch (p.kind()) {
            case BuildPayload.SITE -> {
                if (p.total() > 0 && (site == null || !p.cursor().equals(site.cursor()))) RECENT.add(new Placed(p.cursor(), System.currentTimeMillis()));
                if (RECENT.size() > 40) RECENT.removeFirst();
                site = p;
            }
            case BuildPayload.SELECTION -> selection = p;
            case BuildPayload.NO_SELECTION -> selection = null;
            default -> { site = null; drone = null; RECENT.clear(); }
        }
    }

    static void reset() { site = selection = null; drone = null; RECENT.clear(); }

    /** 0 to 1 while blocks are being placed, otherwise -1. */
    public static float progress() { return site == null || site.total() == 0 ? -1 : Math.min(1, site.done() / (float) site.total()); }

    static void render(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || site == null && selection == null) return;
        Minecraft mc = Minecraft.getInstance();
        var buffers = mc.renderBuffers().bufferSource();
        PoseStack pose = e.getPoseStack();
        Vec3 cam = e.getCamera().getPosition();
        long now = System.currentTimeMillis();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        float pulse = 0.65f + 0.35f * Mth.sin(now / 300f);
        if (selection != null) LevelRenderer.renderLineBox(pose, lines, box(selection.min(), selection.max()).inflate(0.02), 1, 0.08f, 0.58f, pulse);
        if (site != null && !site.min().equals(site.max())) LevelRenderer.renderLineBox(pose, lines, box(site.min(), site.max()).inflate(0.05), 0.24f, 0.88f, 0.76f, pulse);
        buffers.endBatch(RenderType.lines());

        if (site != null) {
            VertexConsumer glow = buffers.getBuffer(RenderType.debugQuads());
            for (Placed p : RECENT) {
                float left = 1 - (now - p.at) / 700f;
                if (left > 0) cube(pose, glow, new AABB(p.pos).inflate(0.03 + 0.12 * (1 - left)), 0.3f, 0.95f, 0.85f, left * 0.3f);
            }
            boolean busy = site.total() > 0;
            Vec3 goal = busy ? Vec3.atCenterOf(site.cursor()).add(Math.sin(now / 500.0) * 1.5, 3, Math.cos(now / 500.0) * 1.5)
                    : new Vec3((site.min().getX() + site.max().getX() + 1) / 2.0, site.max().getY() + 3 + Math.sin(now / 600.0) * 0.4, (site.min().getZ() + site.max().getZ() + 1) / 2.0);
            drone = drone == null ? goal : drone.lerp(goal, 0.12);
            if (busy) beam(pose, glow, drone, Vec3.atCenterOf(site.cursor()), pulse);
            pose.pushPose();
            pose.translate(drone.x, drone.y, drone.z);
            pose.mulPose(Axis.YP.rotationDegrees(now / 8 % 360));
            pose.mulPose(Axis.XP.rotationDegrees(45));
            cube(pose, glow, new AABB(-0.16, -0.16, -0.16, 0.16, 0.16, 0.16), 1, 0.08f, 0.58f, 0.95f);
            cube(pose, glow, new AABB(-0.28, -0.28, -0.28, 0.28, 0.28, 0.28), 0.2f, 0.9f, 0.8f, 0.2f);
            pose.popPose();
            buffers.endBatch(RenderType.debugQuads());
        }
        pose.popPose();
    }

    private static AABB box(BlockPos a, BlockPos b) { return new AABB(a.getX(), a.getY(), a.getZ(), b.getX() + 1, b.getY() + 1, b.getZ() + 1); }

    private static void beam(PoseStack pose, VertexConsumer out, Vec3 a, Vec3 b, float pulse) {
        double w = 0.03 + 0.02 * pulse;
        for (Vec3 side : new Vec3[]{new Vec3(w, 0, 0), new Vec3(0, 0, w)})
            quad(pose, out, a.add(side), a.subtract(side), b.subtract(side), b.add(side), 0.3f, 1, 0.9f, 0.7f);
    }

    private static void cube(PoseStack pose, VertexConsumer out, AABB b, float r, float g, float bl, float a) {
        Vec3[] c = new Vec3[8];
        for (int i = 0; i < 8; i++) c[i] = new Vec3((i & 1) == 0 ? b.minX : b.maxX, (i & 2) == 0 ? b.minY : b.maxY, (i & 4) == 0 ? b.minZ : b.maxZ);
        for (int[] f : new int[][]{{0, 1, 3, 2}, {4, 5, 7, 6}, {0, 1, 5, 4}, {2, 3, 7, 6}, {0, 2, 6, 4}, {1, 3, 7, 5}}) quad(pose, out, c[f[0]], c[f[1]], c[f[2]], c[f[3]], r, g, bl, a);
    }

    /** Both sides, so it is visible from anywhere. */
    private static void quad(PoseStack pose, VertexConsumer out, Vec3 a, Vec3 b, Vec3 c, Vec3 d, float r, float g, float bl, float alpha) {
        for (Vec3 v : new Vec3[]{a, b, c, d, d, c, b, a}) out.addVertex(pose.last(), (float) v.x, (float) v.y, (float) v.z).setColor(r, g, bl, alpha);
    }

    /** Progress at the top of the screen while the window is closed. */
    static void hud(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        String status = ClaudeChatScreen.status();
        if (status.isEmpty() || mc.screen instanceof ClaudeChatScreen || mc.options.hideGui) return;
        int w = Math.max(150, mc.font.width(status) + 30), x = (g.guiWidth() - w) / 2, y = 6;
        Style.panel(g, x, y, w, 24);
        g.drawString(mc.font, Style.spinner(), x + 7, y + 6, Style.ORANGE, false);
        g.drawString(mc.font, status, x + 19, y + 6, Style.TEXT, false);
        Style.bar(g, x + 6, y + 18, w - 12, progress());
    }
}
