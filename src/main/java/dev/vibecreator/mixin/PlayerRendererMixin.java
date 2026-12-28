package dev.vibecreator.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.vibecreator.ui.SupermanFlight;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tips the body forward, along the line of flight. */
@Mixin(PlayerRenderer.class)
abstract class PlayerRendererMixin {
    @Inject(method = "setupRotations(Lnet/minecraft/client/player/AbstractClientPlayer;Lcom/mojang/blaze3d/vertex/PoseStack;FFFF)V", at = @At("TAIL"))
    private void vibecreator$fly(AbstractClientPlayer p, PoseStack pose, float bob, float bodyYaw, float partial, float scale, CallbackInfo ci) {
        float lean = SupermanFlight.lean(p, partial);
        if (lean == 0) return;
        pose.translate(0, 0.9f, 0); // around the middle, where the hitbox is
        pose.mulPose(Axis.XP.rotationDegrees(lean * (-90 - p.getViewXRot(partial))));
        pose.translate(0, -0.9f, 0);
    }
}
