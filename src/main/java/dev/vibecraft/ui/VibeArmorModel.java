package dev.vibecraft.ui;

import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;

import java.util.List;
import net.minecraft.util.Mth;

/** The shape of the Vibe Armor: a close-fitting suit, and on it thin plates, a small core, a spine and flat thrusters. */
final class VibeArmorModel {
    private static final boolean OUTER = true, INNER = false;

    /**
     * @param at corner of the texture (u, v) and size (w, h, d); tools/textures.py reads these lines to paint them
     * @param x corner of the box, before it is turned around its middle by the angles in degrees
     */
    private record Box(String part, boolean outer, String name, int[] at, float x, float y, float z, float pitch, float yaw, float roll, boolean mirror) {}

    private static final List<Box> BOXES = List.of(
            new Box("head", OUTER, "jaw", new int[]{0, 32, 5, 3, 1}, -2.5f, -3.1f, -5.15f, 7, 0, 0, false),
            new Box("head", OUTER, "temple", new int[]{12, 32, 1, 3, 4}, 4, -5.6f, -2.4f, 0, 0, 0, false),
            new Box("head", OUTER, "temple", new int[]{12, 32, 1, 3, 4}, -5, -5.6f, -2.4f, 0, 0, 0, true),
            new Box("head", OUTER, "nape", new int[]{22, 32, 5, 3, 1}, -2.5f, -3.2f, 4.2f, -6, 0, 0, false),
            new Box("body", OUTER, "chest", new int[]{34, 32, 4, 4, 1}, 0.15f, 1, -3.25f, -3, -7, 0, false),
            new Box("body", OUTER, "chest", new int[]{34, 32, 4, 4, 1}, -4.15f, 1, -3.25f, -3, 7, 0, true),
            new Box("body", OUTER, "core", new int[]{44, 32, 2, 2, 1}, -1, 2.3f, -3.75f, 0, 0, 0, false),
            new Box("body", OUTER, "abs", new int[]{50, 32, 4, 5, 1}, -2, 5.9f, -3.05f, 2, 0, 0, false),
            new Box("body", OUTER, "spine", new int[]{0, 39, 3, 9, 1}, -1.5f, 0.8f, 2.2f, 0, 0, 0, false),
            new Box("left_arm", OUTER, "cap", new int[]{8, 39, 5, 3, 6}, -1, -3.15f, -3, 0, 0, 4, false),
            new Box("right_arm", OUTER, "cap", new int[]{8, 39, 5, 3, 6}, -4, -3.15f, -3, 0, 0, -4, true),
            new Box("left_arm", OUTER, "bracer", new int[]{30, 39, 1, 5, 3}, 2.95f, 4, -1.5f, 0, 0, -2, false),
            new Box("right_arm", OUTER, "bracer", new int[]{30, 39, 1, 5, 3}, -3.95f, 4, -1.5f, 0, 0, 2, true),
            new Box("left_arm", OUTER, "elbow", new int[]{38, 39, 2, 2, 1}, 0, 2.4f, 2, 0, 0, 0, false),
            new Box("right_arm", OUTER, "elbow", new int[]{38, 39, 2, 2, 1}, -2, 2.4f, 2, 0, 0, 0, true),
            new Box("left_leg", OUTER, "shin", new int[]{44, 39, 3, 4, 1}, -1.5f, 6.9f, -3.05f, -3, 0, 0, false),
            new Box("right_leg", OUTER, "shin", new int[]{44, 39, 3, 4, 1}, -1.5f, 6.9f, -3.05f, -3, 0, 0, true),
            new Box("left_leg", OUTER, "toe", new int[]{52, 39, 4, 2, 1}, -2, 10.3f, -3.35f, 0, 0, 0, false),
            new Box("right_leg", OUTER, "toe", new int[]{52, 39, 4, 2, 1}, -2, 10.3f, -3.35f, 0, 0, 0, true),
            new Box("left_leg", OUTER, "thruster", new int[]{0, 49, 2, 2, 1}, -1, 8.6f, 2.15f, 0, 0, 0, false),
            new Box("right_leg", OUTER, "thruster", new int[]{0, 49, 2, 2, 1}, -1, 8.6f, 2.15f, 0, 0, 0, true),
            new Box("left_leg", INNER, "hip", new int[]{0, 32, 1, 4, 3}, 1.75f, 0.6f, -1.5f, 0, 0, -3, false),
            new Box("right_leg", INNER, "hip", new int[]{0, 32, 1, 4, 3}, -2.75f, 0.6f, -1.5f, 0, 0, 3, true),
            new Box("left_leg", INNER, "thigh", new int[]{8, 32, 3, 3, 1}, -1.5f, 1, -2.75f, -2, 0, 0, false),
            new Box("right_leg", INNER, "thigh", new int[]{8, 32, 3, 3, 1}, -1.5f, 1, -2.75f, -2, 0, 0, true),
            new Box("left_leg", INNER, "knee", new int[]{16, 32, 2, 2, 1}, -1, 4.7f, -2.95f, -4, 0, 0, false),
            new Box("right_leg", INNER, "knee", new int[]{16, 32, 2, 2, 1}, -1, 4.7f, -2.95f, -4, 0, 0, true));

    private VibeArmorModel() {}

    /** @param grow how far it stands off; the glowing copy uses a little more so that it lies on top */
    static <T extends LivingEntity> HumanoidArmorModel<T> create(boolean outer, float grow) {
        var mesh = HumanoidArmorModel.createBodyLayer(new CubeDeformation((outer ? 0.58f : 0.38f) + grow));
        int n = 0;
        for (Box b : BOXES) if (b.outer == outer) {
            int[] a = b.at;
            mesh.getRoot().getChild(b.part).addOrReplaceChild(b.name + n++, CubeListBuilder.create().texOffs(a[0], a[1]).mirror(b.mirror)
                    .addBox(-a[2] / 2f, -a[3] / 2f, -a[4] / 2f, a[2], a[3], a[4], new CubeDeformation(grow)),
                    PartPose.offsetAndRotation(b.x + a[2] / 2f, b.y + a[3] / 2f, b.z + a[4] / 2f, b.pitch * Mth.DEG_TO_RAD, b.yaw * Mth.DEG_TO_RAD, b.roll * Mth.DEG_TO_RAD));
        }
        return new HumanoidArmorModel<>(LayerDefinition.create(mesh, 64, 128).bakeRoot());
    }

    /** Used by every creature that wears it, armor stands included. */
    static final class Extension implements IClientItemExtensions {
        private HumanoidArmorModel<LivingEntity> outer, inner;
        @Override public HumanoidModel<?> getHumanoidArmorModel(LivingEntity e, ItemStack s, EquipmentSlot slot, HumanoidModel<?> original) {
            if (outer == null) { outer = create(true, 0); inner = create(false, 0); }
            return slot == EquipmentSlot.LEGS ? inner : outer;
        }
    }
}
