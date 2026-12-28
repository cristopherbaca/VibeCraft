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

/** The shape of the Vibe Armor: vanilla's armor boxes and the plates, reactor, fins and thrusters on them. */
final class VibeArmorModel {
    private static final boolean OUTER = true, INNER = false;

    /** @param at corner of the texture (u, v), corner of the box (x, y, z), size (w, h, d); tools/textures.py reads these lines to paint them */
    private record Box(String part, boolean outer, String name, int[] at, float dx, float dy, float dz) {}

    private static final List<Box> BOXES = List.of(
            new Box("head", OUTER, "crest", new int[]{0, 32, 0, -10, -5, 1, 1, 9}, -0.5f, 0.2f, -0.6f),
            new Box("head", OUTER, "brow", new int[]{20, 32, -4, -6, -6, 9, 1, 1}, -0.5f, -0.6f, 0.2f),
            new Box("head", OUTER, "jaw", new int[]{20, 34, -3, -2, -6, 6, 2, 1}, 0, 0.6f, 0.3f),
            new Box("head", OUTER, "fin", new int[]{0, 42, 5, -8, -1, 1, 5, 4}, -0.2f, 0, -0.5f),
            new Box("head", OUTER, "fin", new int[]{0, 42, -6, -8, -1, 1, 5, 4}, 0.2f, 0, -0.5f),
            new Box("body", OUTER, "core", new int[]{34, 34, -1, 3, -5, 3, 3, 2}, -0.5f, 0, 0.6f),
            new Box("body", OUTER, "plate", new int[]{10, 42, -5, 1, -4, 3, 5, 1}, 0.3f, 0, 0.2f),
            new Box("body", OUTER, "plate", new int[]{10, 42, 2, 1, -4, 3, 5, 1}, -0.3f, 0, 0.2f),
            new Box("body", OUTER, "spine", new int[]{18, 42, -2, 1, 3, 4, 8, 2}, 0, 0, -0.5f),
            new Box("right_arm", OUTER, "shoulder", new int[]{40, 42, -5, -4, -3, 5, 4, 7}, 0.2f, 0.4f, -0.5f),
            new Box("left_arm", OUTER, "shoulder", new int[]{40, 42, 0, -4, -3, 5, 4, 7}, -0.2f, 0.4f, -0.5f),
            new Box("right_arm", OUTER, "pauldron", new int[]{0, 54, -5, -5, -2, 4, 1, 5}, 0, 0.5f, -0.5f),
            new Box("left_arm", OUTER, "pauldron", new int[]{0, 54, 1, -5, -2, 4, 1, 5}, 0, 0.5f, -0.5f),
            new Box("right_arm", OUTER, "cuff", new int[]{18, 54, -5, 6, -1, 1, 4, 2}, 0.2f, 0, 0),
            new Box("left_arm", OUTER, "cuff", new int[]{18, 54, 4, 6, -1, 1, 4, 2}, -0.2f, 0, 0),
            new Box("right_leg", OUTER, "thruster", new int[]{24, 54, -1, 8, 3, 2, 3, 2}, 0, 0, -0.3f),
            new Box("left_leg", OUTER, "thruster", new int[]{24, 54, -1, 8, 3, 2, 3, 2}, 0, 0, -0.3f),
            new Box("right_leg", OUTER, "toe", new int[]{32, 54, -2, 10, -4, 4, 2, 1}, 0, 0.5f, 0.2f),
            new Box("left_leg", OUTER, "toe", new int[]{32, 54, -2, 10, -4, 4, 2, 1}, 0, 0.5f, 0.2f),
            new Box("right_leg", INNER, "hip", new int[]{0, 32, -3, 1, -1, 1, 5, 3}, -0.2f, 0, -0.5f),
            new Box("left_leg", INNER, "hip", new int[]{0, 32, 2, 1, -1, 1, 5, 3}, 0.2f, 0, -0.5f),
            new Box("right_leg", INNER, "knee", new int[]{8, 32, -1, 5, -3, 3, 2, 1}, -0.5f, 0, -0.2f),
            new Box("left_leg", INNER, "knee", new int[]{8, 32, -1, 5, -3, 3, 2, 1}, -0.5f, 0, -0.2f),
            new Box("body", INNER, "belt", new int[]{16, 32, -2, 10, -3, 4, 2, 1}, 0, -0.4f, -0.2f));

    private VibeArmorModel() {}

    /** @param grow how far it stands off; the glowing copy uses a little more so that it lies on top */
    static <T extends LivingEntity> HumanoidArmorModel<T> create(boolean outer, float grow) {
        var mesh = HumanoidArmorModel.createBodyLayer(new CubeDeformation((outer ? 1 : 0.5f) + grow));
        int n = 0;
        for (Box b : BOXES) if (b.outer == outer) {
            int[] a = b.at;
            mesh.getRoot().getChild(b.part).addOrReplaceChild(b.name + n++, CubeListBuilder.create().texOffs(a[0], a[1]).addBox(a[2] + b.dx, a[3] + b.dy, a[4] + b.dz, a[5], a[6], a[7], new CubeDeformation(grow)), PartPose.ZERO);
        }
        return new HumanoidArmorModel<>(LayerDefinition.create(mesh, 64, 64).bakeRoot());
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
