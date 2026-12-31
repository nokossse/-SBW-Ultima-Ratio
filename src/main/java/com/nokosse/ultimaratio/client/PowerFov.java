package com.nokosse.ultimaratio.client;

import com.atsuishio.superbwarfare.client.overlay.weapon.AircraftHud;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.event.ClientEventHandler;
import com.nokosse.ultimaratio.UltimaRatio;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Third person on a plane: the field of view widens with the power gauge. Under 30 % the player's own FOV, rising to +5°
 * at 100 %, then up to +10° more as the orange bar fills (SBW: power 1 to 3). In first person the field of view is
 * fixed at {@value #COCKPIT_FOV}, where the cockpit reads best.
 */
@Mod.EventBusSubscriber(modid = UltimaRatio.MODID, value = Dist.CLIENT)
public final class PowerFov {
    private static final int COCKPIT_FOV = 75;

    private PowerFov() {
    }

    private static double extra;
    private static long last;

    @SubscribeEvent
    public static void onFov(ViewportEvent.ComputeFov event) {
        if (!event.usedConfiguredFov()) {
            return; // the second call of the frame is the hand
        }
        var mc = Minecraft.getInstance();
        double target = 0;
        if (mc.player != null && mc.player.getVehicle() instanceof VehicleEntity plane
                && AircraftHud.ID.equals(plane.computed().getHudType())
                && !mc.options.getCameraType().isFirstPerson()
                && !ClientEventHandler.zoomVehicle && !RafaleSounds.inCockpit(plane)) {
            float power = plane.getPower();
            target = 5 * Mth.clamp((power - 0.3F) / 0.7F, 0, 1) + 10 * Mth.clamp((power - 1) / 2, 0, 1);
        }
        long now = System.nanoTime();
        // eased over about a second, whatever the frame rate
        extra += (target - extra) * (1 - Math.exp(-(now - last) / 0.4e9));
        last = now;
        // the weapon zoom keeps its own field of view
        boolean cockpit = mc.player != null && mc.player.getVehicle() instanceof VehicleEntity jet
                && AircraftHud.ID.equals(jet.computed().getHudType())
                && mc.options.getCameraType().isFirstPerson() && !ClientEventHandler.zoomVehicle;
        event.setFOV(cockpit ? COCKPIT_FOV : event.getFOV() + extra);
    }
}
