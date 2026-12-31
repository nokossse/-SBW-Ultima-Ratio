package com.nokosse.ultimaratio.mixin;

import com.atsuishio.superbwarfare.client.overlay.weapon.AircraftHud;
import com.nokosse.ultimaratio.client.JetHud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** In a cockpit with a HUD glass, SBW's full-screen aircraft HUD gives way to the one on the glass (JetHud). */
@Mixin(value = AircraftHud.class, remap = false)
public abstract class AircraftHudMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void ultimaratio$glassHud(CallbackInfo ci) {
        if (JetHud.replacesScreenHud()) {
            ci.cancel();
        }
    }
}
