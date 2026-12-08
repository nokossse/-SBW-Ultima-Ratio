package com.nokosse.ultimaratio.mixin;

import com.atsuishio.superbwarfare.event.ClientMouseHandler;
import com.nokosse.ultimaratio.client.NacelleCam;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** While the nacelle camera has the mouse, the player does not turn. */
@Mixin(value = ClientMouseHandler.class, remap = false)
public abstract class NacelleLookMixin {
    @Inject(method = "changeSensitivity", at = @At("HEAD"), cancellable = true)
    private static void ultimaratio$noLook(double original, CallbackInfoReturnable<Double> cir) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && NacelleCam.active(mc.player)) {
            cir.setReturnValue(0.0);
        }
    }
}
