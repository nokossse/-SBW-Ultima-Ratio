package com.nokosse.ultimaratio.mixin;

import com.atsuishio.superbwarfare.data.vehicle.subdata.CameraBone;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.entity.vehicle.utils.VehicleCameraBoneUtils;
import com.nokosse.ultimaratio.client.NacelleCam;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** In nacelle mode the view is the pod's, not the cockpit's: no camera bone then (the Rafale has none for its pod). */
@Mixin(value = VehicleCameraBoneUtils.class, remap = false)
public abstract class NacelleCameraBoneMixin {
    @Inject(method = "getCameraBone(Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;I)Lcom/atsuishio/superbwarfare/data/vehicle/subdata/CameraBone;", at = @At("HEAD"), cancellable = true)
    private static void ultimaratio$pod(VehicleEntity vehicle, int seat, CallbackInfoReturnable<CameraBone> cir) {
        var player = Minecraft.getInstance().player;
        if (player != null && player.getVehicle() == vehicle && vehicle.getSeatIndex(player) == seat && NacelleCam.active(player)) {
            cir.setReturnValue(null);
        }
    }
}
