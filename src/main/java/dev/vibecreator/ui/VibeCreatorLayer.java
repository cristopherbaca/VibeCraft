package dev.vibecreator.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.vibecreator.item.VibeCreatorGear;
import dev.vibecreator.mod.VibeCreator;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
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

/** The parts of the VibeCreator set that glow in the dark: the circuit lines and the eyes. */
final class VibeCreatorLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static final RenderType GLOW_1 = RenderType.eyes(texture("glow_1")), GLOW_2 = RenderType.eyes(texture("glow_2")), EYES = RenderType.eyes(texture("glow_eyes"));

    private final HumanoidArmorModel<AbstractClientPlayer> outer = model(1.06f), inner = model(0.56f);


    private VibeCreatorLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) { super(parent); }

    static void register(EntityRenderersEvent.AddLayers event) {
        for (var skin : event.getSkins()) if (event.getSkin(skin) instanceof PlayerRenderer r) r.addLayer(new VibeCreatorLayer(r));
    }

    private static ResourceLocation texture(String name) { return ResourceLocation.fromNamespaceAndPath(VibeCreator.MOD_ID, "textures/models/armor/vibecreator_" + name + ".png"); }

    private static HumanoidArmorModel<AbstractClientPlayer> model(float grow) {
        return new HumanoidArmorModel<>(LayerDefinition.create(HumanoidArmorModel.createBodyLayer(new CubeDeformation(grow)), 64, 32).bakeRoot());
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer p, float limbSwing, float limbSwingAmount, float partial, float age, float yaw, float pitch) {
        if (p.isInvisible()) return;
        boolean chest = p.getItemBySlot(EquipmentSlot.CHEST).is(VibeCreatorGear.CHESTPLATE);
        float hue = age * 0.008f;
        VertexConsumer lines = buffers.getBuffer(GLOW_2);
        if (p.getItemBySlot(EquipmentSlot.LEGS).is(VibeCreatorGear.LEGGINGS)) {
            lines(pose, new Rainbow(lines, hue + 8 / 32f), inner, inner.body);
            lines(pose, new Rainbow(lines, hue + 20 / 32f), inner, inner.leftLeg, inner.rightLeg);
        }
        lines = buffers.getBuffer(GLOW_1);
        if (p.getItemBySlot(EquipmentSlot.FEET).is(VibeCreatorGear.BOOTS)) lines(pose, new Rainbow(lines, hue + 20 / 32f), outer, outer.leftLeg, outer.rightLeg);
        if (chest) lines(pose, new Rainbow(lines, hue + 8 / 32f), outer, outer.body, outer.leftArm, outer.rightArm);
        if (p.getItemBySlot(EquipmentSlot.HEAD).is(VibeCreatorGear.HELMET)) {
            lines(pose, new Rainbow(lines, hue), outer, outer.head);
            lines(pose, buffers.getBuffer(EYES), outer, outer.head);
        }
    }

    /** Colors each corner by its height on the player, so one rainbow runs from head to foot. */
    private record Rainbow(VertexConsumer out, float hue) implements VertexConsumer {
        @Override public void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light, float nx, float ny, float nz) {
            float row = v * 32; // armor texture rows: head sides 8 to 16, all other sides 20 to 32
            float down = row <= 16 ? Math.max(0, row - 8) : Math.max(0, row - 20);
            out.addVertex(x, y, z, 0xFF000000 | Mth.hsvToRgb(Mth.positiveModulo(hue + down / 32, 1), 0.9f, 1), u, v, overlay, light, nx, ny, nz);
        }
        @Override public VertexConsumer addVertex(float x, float y, float z) { out.addVertex(x, y, z); return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { out.setColor(r, g, b, a); return this; }
        @Override public VertexConsumer setUv(float u, float v) { out.setUv(u, v); return this; }
        @Override public VertexConsumer setUv1(int u, int v) { out.setUv1(u, v); return this; }
        @Override public VertexConsumer setUv2(int u, int v) { out.setUv2(u, v); return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { out.setNormal(x, y, z); return this; }
    }

    /** The same shapes as the armor, a hair larger, with only the light on them. */
    private void lines(PoseStack pose, VertexConsumer out, HumanoidArmorModel<AbstractClientPlayer> model, ModelPart... parts) {
        getParentModel().copyPropertiesTo(model);
        for (ModelPart part : parts) part.render(pose, out, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, -1);
    }
}
