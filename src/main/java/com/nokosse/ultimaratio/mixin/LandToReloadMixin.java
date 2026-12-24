package com.nokosse.ultimaratio.mixin;

import com.atsuishio.superbwarfare.data.gun.GunData;
import com.atsuishio.superbwarfare.data.gun.value.ReloadState;
import com.atsuishio.superbwarfare.data.vehicle.subdata.EngineType;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.event.GunEventHandler;
import com.nokosse.ultimaratio.UltimaRatioConfig;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Config Land_to_reload_aircraft: an airplane that is not parked ticks its weapons as if not held, so SBW neither starts nor
 * advances a reload; one already running is dropped.
 */
@Mixin(value = GunEventHandler.class, remap = false)
public abstract class LandToReloadMixin {
    @ModifyVariable(method = "gunTick(Lnet/minecraft/world/entity/Entity;Lcom/atsuishio/superbwarfare/data/gun/GunData;ZD)V",
            at = @At("HEAD"), argsOnly = true)
    private boolean ultimaratio$landToReload(boolean inMainHand, Entity shooter, GunData data) {
        if (!(shooter instanceof VehicleEntity vehicle) || vehicle.level().isClientSide
                || !UltimaRatioConfig.LAND_TO_RELOAD_AIRCRAFT.get()
                || vehicle.computed().getEngineType() != EngineType.AIRCRAFT
                // under 0.03 blocks/tick (2 km/h) on the ground
                || (vehicle.onGround() && vehicle.getDeltaMovement().horizontalDistanceSqr() < 0.001)) {
            return inMainHand;
        }
        // forget a reload asked for in flight (R key)
        data.reload.reloadStarter.start();
        data.reload.singleReloadStarter.start();
        if (data.reloading()) {
            data.reload.setState(ReloadState.NOT_RELOADING);
            data.reload.reloadTimer.reset();
            data.reload.setStage(0);
            data.reload.prepareTimer.reset();
            data.reload.prepareLoadTimer.reset();
            data.reload.iterativeLoadTimer.reset();
            data.reload.finishTimer.reset();
            data.nbtVersion.invalidateStructural();
        }
        return false;
    }
}
