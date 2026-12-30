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

/**
 * The shape of the Vibe Armor, an exoskeleton: a slim flexible suit, and standing off it separate plates with their joints,
 * pistons and a back unit in between. Wide at the shoulders and forearms, narrow at the waist and ankles.
 */
final class VibeArmorModel {
    private static final boolean OUTER = true, INNER = false, PAIR = true, ONE = false;

    /**
     * @param part head, body, arm or leg
     * @param at corner of the texture (u, v) and size (w, h, d); tools/textures.py reads these lines to paint them
     * @param x corner of the box, before it is turned around its middle by the angles in degrees
     * @param fat added on every side, for sizes between whole units
     * @param pair given for the wearer's left side and repeated as a mirror image on the right
     */
    private record Box(String part, boolean outer, String name, int[] at, float x, float y, float z, float pitch, float yaw, float roll, float fat, boolean pair) {}

    private static final List<Box> BOXES = List.of(
            new Box("head", OUTER, "crest", new int[]{26, 32, 2, 1, 7}, -1, -9.05f, -3.9f, 3, 0, 0, 0, ONE),
            new Box("head", OUTER, "brow", new int[]{26, 55, 7, 1, 2}, -3.5f, -6.75f, -5.75f, 12, 0, 0, 0.1f, ONE),
            new Box("head", OUTER, "fairing", new int[]{0, 32, 1, 2, 7}, 4.15f, -7.1f, -3.7f, 9, 0, 0, 0, PAIR),
            new Box("head", OUTER, "cheek", new int[]{44, 32, 1, 3, 5}, 4.05f, -3.5f, -4.9f, -8, -4, 0, 0, PAIR),
            new Box("head", OUTER, "jaw", new int[]{44, 55, 4, 2, 1}, -2, -2.1f, -5.6f, 14, 0, 0, 0.15f, ONE),
            new Box("head", OUTER, "optic", new int[]{54, 55, 2, 2, 1}, -4.6f, -5.55f, -5.35f, 0, 0, 0, -0.1f, ONE),
            new Box("head", OUTER, "nape", new int[]{42, 49, 6, 3, 1}, -3, -2.9f, 4.35f, -14, 0, 0, 0, ONE),
            new Box("body", OUTER, "chest", new int[]{50, 41, 4, 4, 2}, 0.12f, 0.8f, -3.75f, -7, -9, 0, 0, PAIR),
            new Box("body", OUTER, "sternum", new int[]{20, 49, 2, 4, 1}, -1, 1.1f, -4.35f, -5, 0, 0, -0.1f, ONE),
            new Box("body", OUTER, "rib", new int[]{6, 59, 3, 1, 1}, 0.8f, 5.35f, -3.1f, 0, -6, -12, 0, PAIR),
            new Box("body", OUTER, "rib", new int[]{6, 59, 3, 1, 1}, 0.6f, 6.85f, -2.95f, 0, -6, -16, -0.08f, PAIR),
            new Box("body", OUTER, "abs", new int[]{0, 49, 2, 5, 1}, -1, 5.5f, -3.1f, 3, 0, 0, 0, ONE),
            new Box("body", OUTER, "pack", new int[]{34, 41, 6, 5, 2}, -3, 0.7f, 2.15f, 5, 0, 0, 0, ONE),
            new Box("body", OUTER, "vent", new int[]{26, 49, 1, 4, 1}, 1.5f, 1.1f, 4, 9, 0, -7, 0, PAIR),
            new Box("body", OUTER, "spine", new int[]{6, 49, 2, 5, 1}, -1, 5.7f, 2.3f, -3, 0, 0, 0, ONE),
            new Box("arm", OUTER, "pauldron", new int[]{0, 41, 5, 2, 6}, -0.9f, -3.75f, -3, 0, 0, 13, 0, PAIR),
            new Box("arm", OUTER, "lame", new int[]{22, 41, 1, 3, 5}, 3.45f, -2, -2.5f, 0, 0, -9, 0, PAIR),
            new Box("arm", OUTER, "piston", new int[]{30, 49, 1, 4, 1}, 2.95f, 0.9f, 0.55f, 0, 0, 3, -0.22f, PAIR),
            new Box("arm", OUTER, "elbow", new int[]{56, 49, 1, 2, 2}, 3.05f, 3.2f, -1.4f, 0, 0, 0, 0, PAIR),
            new Box("arm", OUTER, "gauntlet", new int[]{16, 32, 1, 5, 4}, 3.1f, 4.9f, -2, 0, 0, 4, 0.1f, PAIR),
            new Box("arm", OUTER, "vambrace", new int[]{34, 49, 3, 4, 1}, -0.4f, 5.2f, -3.2f, 4, 0, 0, 0.05f, PAIR),
            new Box("leg", OUTER, "shin", new int[]{12, 49, 3, 5, 1}, -1.5f, 6.1f, -3.35f, 6, 0, 0, 0.1f, PAIR),
            new Box("leg", OUTER, "calf", new int[]{0, 55, 3, 3, 1}, -1.5f, 6.3f, 2.35f, -8, 0, 0, 0, PAIR),
            new Box("leg", OUTER, "ankle", new int[]{8, 55, 1, 2, 2}, 1.85f, 8.8f, -0.9f, 0, 0, 0, -0.05f, PAIR),
            new Box("leg", OUTER, "toe", new int[]{14, 55, 4, 2, 2}, -2, 10.15f, -4, 5, 0, 0, 0.1f, PAIR),
            new Box("leg", OUTER, "thruster", new int[]{0, 59, 2, 2, 1}, -1, 9.5f, 2.3f, 8, 0, 0, 0.05f, PAIR),
            new Box("body", INNER, "buckle", new int[]{26, 32, 3, 2, 1}, -1.5f, 9.8f, -3.05f, 0, 0, 0, 0, ONE),
            new Box("leg", INNER, "hip", new int[]{0, 32, 1, 3, 3}, 2.05f, 0.3f, -1.5f, 0, 0, -3, 0, PAIR),
            new Box("leg", INNER, "thigh", new int[]{8, 32, 3, 4, 1}, -1.35f, 0.9f, -3, -3, -5, 0, 0, PAIR),
            new Box("leg", INNER, "rod", new int[]{16, 32, 1, 4, 1}, 1.95f, 2.6f, 0.2f, 0, 0, 3, -0.22f, PAIR),
            new Box("leg", INNER, "knee", new int[]{34, 32, 3, 2, 1}, -1.5f, 4.75f, -3.35f, -9, 0, 0, 0, PAIR),
            new Box("leg", INNER, "pivot", new int[]{20, 32, 1, 2, 2}, 1.9f, 5, -1, 0, 0, 0, -0.1f, PAIR));

    private VibeArmorModel() {}

    /** @param grow how far it stands off; the glowing copy uses a little more so that it lies on top */
    static <T extends LivingEntity> HumanoidArmorModel<T> create(boolean outer, float grow) {
        // The suit has to clear the second layer of player skins: a quarter on the body, half a unit on the head.
        var mesh = HumanoidArmorModel.createBodyLayer(new CubeDeformation((outer ? 0.46f : 0.38f) + grow));
        var root = mesh.getRoot();
        if (outer) root.addOrReplaceChild("head", CubeListBuilder.create().texOffs(0, 0).addBox(-4, -8, -4, 8, 8, 8, new CubeDeformation(0.56f + grow)), PartPose.ZERO);
        int n = 0;
        for (Box b : BOXES) if (b.outer == outer) for (int side = b.pair ? 0 : 1; side < 2; side++) {
            boolean limb = b.part.equals("arm") || b.part.equals("leg"), right = b.pair && side == 1;
            int[] a = b.at;
            float sign = right ? -1 : 1;
            root.getChild(limb ? (right ? "right_" : "left_") + b.part : b.part).addOrReplaceChild(b.name + n++, CubeListBuilder.create().texOffs(a[0], a[1]).mirror(right)
                    .addBox(-a[2] / 2f, -a[3] / 2f, -a[4] / 2f, a[2], a[3], a[4], new CubeDeformation(b.fat + grow)),
                    PartPose.offsetAndRotation(sign * (b.x + a[2] / 2f), b.y + a[3] / 2f, b.z + a[4] / 2f, b.pitch * Mth.DEG_TO_RAD, sign * b.yaw * Mth.DEG_TO_RAD, sign * b.roll * Mth.DEG_TO_RAD));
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
