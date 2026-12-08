package com.nokosse.ultimaratio.mixin;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.entity.vehicle.utils.VehicleClientUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * SBW aims the first-person camera of any turret seat down the first turret's barrel: the Leclerc's weapon station
 * gunner would look where the main gun points. Use the seat's own turret.
 */
@Mixin(value = VehicleClientUtils.class, remap = false)
public abstract class StationCameraMixin {
    @Redirect(method = "getCameraRotation", at = @At(value = "INVOKE",
            target = "Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;getBarrelVector(IF)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 ultimaratio$ownBarrel(VehicleEntity vehicle, int index, float partialTicks) {
        var turret = vehicle.firstControlledTurret(vehicle.getSeatIndex(Minecraft.getInstance().player));
        return turret == null ? vehicle.getBarrelVector(index, partialTicks)
                : vehicle.getBarrelVectorById(turret.getDef().getId(), partialTicks);
    }
}
