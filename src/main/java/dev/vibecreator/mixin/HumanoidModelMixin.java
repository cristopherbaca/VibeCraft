package dev.vibecreator.mixin;

import dev.vibecreator.ui.SupermanFlight;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** One fist forward, the other arm at the side, legs together, eyes ahead. */
@Mixin(HumanoidModel.class)
abstract class HumanoidModelMixin {
    @Shadow @Final public ModelPart head, hat, rightArm, leftArm, rightLeg, leftLeg;

    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void vibecreator$fly(LivingEntity entity, float limbSwing, float limbSwingAmount, float age, float headYaw, float headPitch, CallbackInfo ci) {
        float lean = entity instanceof Player p ? SupermanFlight.lean(p, 1) : 0;
        if (lean == 0) return;
        pose(rightArm, lean, -Mth.PI, 0, 0);
        pose(leftArm, lean, 0.1f, 0, -0.08f);
        pose(rightLeg, lean, 0.05f, 0, 0.03f);
        pose(leftLeg, lean, 0.12f, 0, -0.03f);
        pose(head, lean, -1.1f, 0, 0);
        hat.copyFrom(head);
    }

    private static void pose(ModelPart part, float lean, float x, float y, float z) {
        part.xRot = Mth.lerp(lean, part.xRot, x);
        part.yRot = Mth.lerp(lean, part.yRot, y);
        part.zRot = Mth.lerp(lean, part.zRot, z);
    }
}
