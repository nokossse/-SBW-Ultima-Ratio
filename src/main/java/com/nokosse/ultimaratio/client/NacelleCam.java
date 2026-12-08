package com.nokosse.ultimaratio.client;

import com.atsuishio.superbwarfare.data.gun.GunData;
import com.atsuishio.superbwarfare.data.gun.GunProp;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.event.ClientEventHandler;
import com.nokosse.ultimaratio.UltimaRatio;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The sensor camera SBW had up to 0.8.9 (weapons with UseNacelleCamera, zoomed): the mouse turns the camera and not
 * the aircraft. SBW 0.8.10 only does this for a real turret, which these aircraft do not have, so the two offsets
 * live here. NacelleControlMixin keeps the rest of SBW's nacelle mode (flight input, HUD) switched on.
 */
@Mod.EventBusSubscriber(modid = UltimaRatio.MODID, value = Dist.CLIENT)
public final class NacelleCam {
    /** Degrees away from the aircraft's own camera: the camera is at yaw - this, pitch + this. */
    public static double yaw;
    public static double pitch;

    private static double lastX;
    private static double lastY;
    private static boolean tracking;

    public static boolean active(Player player) {
        // a remote pilot's getVehicle() is the drone too (EntityVehicleMixin)
        if (!(player.getVehicle() instanceof VehicleEntity aircraft)) {
            return false;
        }
        GunData data = aircraft.getGunData(player);
        return ClientEventHandler.zoomVehicle && aircraft.isAerialVehicle()
                && aircraft.controlledTurretIds(aircraft.getSeatIndex(player)).isEmpty()
                && data != null && data.get(GunProp.USE_NACELLE_CAMERA);
    }

    /** Before VsrClientEvents' own (LOW) handlers, which read and rewrite these offsets. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !active(mc.player)) {
            yaw = 0;
            pitch = 0;
            tracking = false;
            return;
        }
        double x = mc.mouseHandler.xpos();
        double y = mc.mouseHandler.ypos();
        if (tracking && mc.screen == null) {
            // vanilla's mouse-to-degrees scale
            double s = mc.options.sensitivity().get() * 0.6 + 0.2;
            double scale = s * s * s * 8 * 0.15;
            yaw = Mth.wrapDegrees(yaw - (x - lastX) * scale);
            pitch = Mth.wrapDegrees(pitch + (y - lastY) * scale);
        }
        lastX = x;
        lastY = y;
        tracking = true;
        event.setYaw((float) (event.getYaw() - yaw));
        event.setPitch((float) (event.getPitch() + pitch));
    }
}
