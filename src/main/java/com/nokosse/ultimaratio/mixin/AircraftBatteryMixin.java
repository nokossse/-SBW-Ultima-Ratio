package com.nokosse.ultimaratio.mixin;

import com.atsuishio.superbwarfare.data.vehicle.subdata.EngineType;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.nokosse.ultimaratio.UltimaRatioConfig;
import net.minecraftforge.energy.IEnergyStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * SBW's baseTick drains the batteries of the inventory, on both sides. Showing a battery as empty makes it skip it:
 * <ul>
 * <li>always on the client: its energy storage only holds the synced value, not its own counter, so any write there
 * (even "+ 0") replaces the real charge with 0 until the server next changes it (flickering, or empty on the ground);</li>
 * <li>for a battery that cannot be drained (the jamming pod);</li>
 * <li>for an airplane when can_aircraft_use_battery = false.</li>
 * </ul>
 */
@Mixin(value = VehicleEntity.class, remap = false)
public abstract class AircraftBatteryMixin {
    // the only getEnergyStored of baseTick is the one of the inventory's batteries
    @Redirect(method = {"baseTick", "m_6075_"},
            at = @At(value = "INVOKE", target = "Lnet/minecraftforge/energy/IEnergyStorage;getEnergyStored()I"))
    private int ultimaratio$aircraftBattery(IEnergyStorage battery) {
        VehicleEntity vehicle = (VehicleEntity) (Object) this;
        if (vehicle.level().isClientSide || !battery.canExtract()
                || !UltimaRatioConfig.CAN_AIRCRAFT_USE_BATTERY.get()
                && vehicle.computed().getEngineType() == EngineType.AIRCRAFT) {
            return 0;
        }
        return battery.getEnergyStored();
    }
}
