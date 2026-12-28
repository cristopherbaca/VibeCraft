package dev.vibecraft.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.vibecraft.item.VibeGear;
import dev.vibecraft.mod.VibeCraft;
import net.minecraft.client.model.HumanoidArmorModel;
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
import dev.vibecraft.item.Abilities;
import dev.vibecraft.item.VibeMode;
import net.minecraft.world.item.ItemStack;

/** The light on the Vibe Armor: seams, core, visor and status lights, and a field that runs over it when Vibe Mode starts. */
final class VibeArmorLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static final RenderType GLOW_1 = RenderType.eyes(texture("glow_1")), GLOW_2 = RenderType.eyes(texture("glow_2")), PLASMA_1 = RenderType.eyes(texture("plasma_1")), PLASMA_2 = RenderType.eyes(texture("plasma_2")), EYES = RenderType.eyes(texture("glow_eyes")), EYES_2 = RenderType.eyes(texture("glow_eyes_2"));

    private final HumanoidArmorModel<AbstractClientPlayer> outer = VibeArmorModel.create(true, 0.04f), inner = VibeArmorModel.create(false, 0.04f), field = VibeArmorModel.create(true, 0.35f);
    private static final ResourceLocation FIELD = texture("field");
    /** When Vibe Mode started, in the player's age; not a number while it is off. */
    private static final java.util.Map<AbstractClientPlayer, Float> STARTED = new java.util.WeakHashMap<>();

    private VibeArmorLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) { super(parent); }

    static void register(EntityRenderersEvent.AddLayers event) {
        for (var skin : event.getSkins()) if (event.getSkin(skin) instanceof PlayerRenderer r) r.addLayer(new VibeArmorLayer(r));
    }

    private static ResourceLocation texture(String name) { return ResourceLocation.fromNamespaceAndPath(VibeCraft.MOD_ID, "textures/models/armor/vibe_" + name + ".png"); }

    /** The color chosen at the Vibe Forge or in the equipment screen. */
    private static int energy(AbstractClientPlayer p) {
        ItemStack s = p.getItemBySlot(EquipmentSlot.CHEST);
        return !s.is(VibeGear.CHESTPLATE) ? Style.BLUE : switch (Abilities.get(s, "color")) { case "violet" -> Style.VIOLET; case "red" -> Style.RED; case "green" -> Style.GREEN; case "gold" -> 0xFFFFC24A; default -> Style.BLUE; };
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer p, float limbSwing, float limbSwingAmount, float partial, float age, float yaw, float pitch) {
        if (p.isInvisible()) return;
        boolean active = VibeMode.isActive(p), head = p.getItemBySlot(EquipmentSlot.HEAD).is(VibeGear.HELMET), chest = p.getItemBySlot(EquipmentSlot.CHEST).is(VibeGear.CHESTPLATE), feet = p.getItemBySlot(EquipmentSlot.FEET).is(VibeGear.BOOTS);
        // Dim at rest, brighter in Vibe Mode and at speed, and for two seconds after it starts.
        float start = STARTED.compute(p, (k, old) -> !active ? Float.NaN : old == null ? -1000 : old.isNaN() ? age : old);
        float flash = active ? Mth.clamp(1 - (age - start) / 40, 0, 1) : 0, level = Math.min(1, (active ? 0.62f : 0.34f) + 0.38f * Math.max(flash, SupermanFlight.lean(p, partial)));
        int circuits = Style.mix(0xFF000000, energy(p), level), plasma = Style.mix(0xFF000000, Style.mix(energy(p), active ? Style.CYAN : energy(p), 0.6f), Math.min(1, level + 0.12f + 0.06f * Mth.sin(age * 0.08f)));
        int visor = Style.mix(0xFF000000, 0xFFFFFFFF, 0.3f + 0.7f * level);
        if (p.getItemBySlot(EquipmentSlot.LEGS).is(VibeGear.LEGGINGS)) {
            lines(pose, buffers.getBuffer(GLOW_2), circuits, inner, inner.body, inner.leftLeg, inner.rightLeg);
            lines(pose, buffers.getBuffer(PLASMA_2), plasma, inner, inner.body);
            lines(pose, buffers.getBuffer(EYES_2), visor, inner, inner.body);
        }
        for (boolean hot : new boolean[]{false, true}) {
            VertexConsumer out = buffers.getBuffer(hot ? PLASMA_1 : GLOW_1);
            int color = hot ? plasma : circuits;
            if (feet) lines(pose, out, color, outer, outer.leftLeg, outer.rightLeg);
            if (chest) lines(pose, out, color, outer, outer.body, outer.leftArm, outer.rightArm);
            if (head) lines(pose, out, color, outer, outer.head);
        }
        if (head) lines(pose, buffers.getBuffer(EYES), visor, outer, outer.head);
        if (flash > 0) lines(pose, buffers.getBuffer(RenderType.energySwirl(FIELD, 0, age * 0.01f % 1)), Style.mix(0xFF000000, energy(p), flash * 0.45f), field, field.head, field.body, field.leftArm, field.rightArm, field.leftLeg, field.rightLeg);
    }

    private void lines(PoseStack pose, VertexConsumer out, int color, HumanoidArmorModel<AbstractClientPlayer> model, ModelPart... parts) {
        getParentModel().copyPropertiesTo(model);
        for (ModelPart part : parts) part.render(pose, out, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, color);
    }
}
