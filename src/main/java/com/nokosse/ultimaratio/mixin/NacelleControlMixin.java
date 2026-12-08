package com.nokosse.ultimaratio.mixin;

import com.atsuishio.superbwarfare.event.ClientEventHandler;
import com.nokosse.ultimaratio.client.NacelleCam;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Aircraft without a sensor turret are in nacelle mode too (see NacelleCam). */
@Mixin(value = ClientEventHandler.class, remap = false)
public abstract class NacelleControlMixin {
    @Inject(method = "isNacelleControl", at = @At("HEAD"), cancellable = true)
    private static void ultimaratio$nacelle(Player player, CallbackInfoReturnable<Boolean> cir) {
        if (NacelleCam.active(player)) {
            cir.setReturnValue(true);
        }
    }
}
