package dev.vibecraft.mixin;

import dev.vibecraft.ui.ClientGear;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The helmet's scan outlines creatures on its wearer's screen only. */
@Mixin(Minecraft.class)
abstract class ScanMixin {
    @Inject(method = "shouldEntityAppearGlowing", at = @At("RETURN"), cancellable = true)
    private void vibecraft$scan(Entity e, CallbackInfoReturnable<Boolean> result) { if (!result.getReturnValueZ() && ClientGear.marks(e)) result.setReturnValue(true); }
}
