package dev.vibebuilding.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.vibebuilding.item.VibecodedGear;
import dev.vibebuilding.mod.VibeBuilding;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

import java.util.List;

/** The parts of the Vibecoded set that glow in the dark: eyes, chest prompt, and wings for the full set. */
final class VibecodedLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static final RenderType EYES = glow("eyes"), CORE = glow("core"), WING = glow("wing"), HORN = glow("horn");

    private VibecodedLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) { super(parent); }

    static void register(EntityRenderersEvent.AddLayers event) {
        for (var skin : event.getSkins()) if (event.getSkin(skin) instanceof PlayerRenderer r) r.addLayer(new VibecodedLayer(r));
    }

    private static RenderType glow(String name) { return RenderType.entityTranslucentEmissive(ResourceLocation.fromNamespaceAndPath(VibeBuilding.MOD_ID, "textures/models/armor/vibecoded_" + name + ".png")); }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer p, float limbSwing, float limbSwingAmount, float partial, float age, float yaw, float pitch) {
        if (p.isInvisible()) return;
        if (p.getItemBySlot(EquipmentSlot.HEAD).is(VibecodedGear.HELMET)) {
            pose.pushPose();
            getParentModel().head.translateAndRotate(pose);
            quad(pose, buffers.getBuffer(EYES), -5, -9, 5, 1, -5.05f, 255);
            for (int side : new int[]{-1, 1}) quad(pose, buffers.getBuffer(HORN), side * 4, -17, side * 12, -7, 0, 245);
            pose.popPose();
        }
        if (p.getItemBySlot(EquipmentSlot.LEGS).is(VibecodedGear.LEGGINGS)) for (var leg : List.of(getParentModel().leftLeg, getParentModel().rightLeg)) cosmic(pose, buffers, leg, -1.2f, 1.5f, 1.2f, 4, -2.56f, 0);
        if (p.getItemBySlot(EquipmentSlot.FEET).is(VibecodedGear.BOOTS)) for (var leg : List.of(getParentModel().leftLeg, getParentModel().rightLeg)) cosmic(pose, buffers, leg, -1.8f, 8.5f, 1.8f, 11, -3.05f, 0);
        if (!p.getItemBySlot(EquipmentSlot.CHEST).is(VibecodedGear.CHESTPLATE)) return;
        cosmic(pose, buffers, getParentModel().body, -3.6f, 0.4f, 3.6f, 8, -3.04f, 0);
        cosmic(pose, buffers, getParentModel().body, -3.6f, 0.4f, 3.6f, 8, -3.04f, 180);
        cosmic(pose, buffers, getParentModel().rightArm, -2, -1.5f, 2, 3.5f, -4.05f, 90);
        cosmic(pose, buffers, getParentModel().leftArm, -2, -1.5f, 2, 3.5f, -4.05f, -90);
        pose.pushPose();
        getParentModel().body.translateAndRotate(pose);
        quad(pose, buffers.getBuffer(CORE), -5, -1, 5, 13, -3.12f, (int) (205 + 50 * Mth.sin(age * 0.12f)));
        if (VibecodedGear.wearsFullSet(p)) {
            boolean flying = !p.onGround();
            float flap = Mth.sin(age * (flying ? 0.35f : 0.08f)) * (flying ? 16 : 4);
            for (int side : new int[]{-1, 1}) {
                pose.pushPose();
                pose.translate(0, 0, 3.4f / 16);
                pose.mulPose(Axis.YP.rotationDegrees(side * -(18 + flap)));
                quad(pose, buffers.getBuffer(WING), side, -13, side * 27, 19, 0, 235);
                pose.popPose();
            }
        }
        pose.popPose();
    }

    /** A window into deep space, drawn with the End portal's own effect. Turned around the part's vertical axis. */
    private static void cosmic(PoseStack pose, MultiBufferSource buffers, ModelPart part, float x0, float y0, float x1, float y1, float z, float turn) {
        VertexConsumer out = buffers.getBuffer(RenderType.endPortal());
        pose.pushPose();
        part.translateAndRotate(pose);
        pose.mulPose(Axis.YP.rotationDegrees(turn));
        float[][] c = {{x0, y1}, {x1, y1}, {x1, y0}, {x0, y0}, {x0, y0}, {x1, y0}, {x1, y1}, {x0, y1}};
        for (float[] v : c) out.addVertex(pose.last(), v[0] / 16, v[1] / 16, z / 16);
        pose.popPose();
    }

    /** A flat picture in model units (16 per block), always at full brightness. */
    private static void quad(PoseStack pose, VertexConsumer out, float x0, float y0, float x1, float y1, float z, int alpha) {
        float[][] corners = {{x0, y1, 0, 1}, {x1, y1, 1, 1}, {x1, y0, 1, 0}, {x0, y0, 0, 0}};
        for (float[] c : corners)
            out.addVertex(pose.last(), c[0] / 16, c[1] / 16, z / 16).setColor(255, 255, 255, alpha).setUv(c[2], c[3]).setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(LightTexture.FULL_BRIGHT).setNormal(0, 1, 0); // facing up gets no shading
    }
}
