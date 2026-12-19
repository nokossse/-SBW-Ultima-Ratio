package com.nokosse.ultimaratio.client;

import com.nokosse.ultimaratio.entity.RafaleEntity;
import net.minecraft.client.Minecraft;

/** Very small first-person camera tremble while the Rafale is on afterburner (Ctrl). */
public final class RafaleCameraShake {
    /** Degrees at full shake. */
    private static final float PITCH = 0.08F;
    private static final float YAW = 0.06F;
    private static final float ROLL = 0.10F;

    private RafaleCameraShake() {
    }

    /**
     * Adds the tremble to {@code angles} (yaw, pitch, roll), the camera once set up: CameraShakeMixin calls it right after
     * Camera.setup, as 1.20.1 posted ComputeCameraAngles there. On NeoForge 1.21.1 that event fires inside setup, before
     * SBW's CameraMixin replaces the angles of a vehicle seat with a camera, so a shake written to the event was lost.
     */
    public static void shake(float[] angles, float partialTick) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !(mc.player.getVehicle() instanceof RafaleEntity rafale)
                || rafale.shake <= 0.001F) {
            return;
        }
        double t = (mc.level.getGameTime() + partialTick) / 20.0;
        float k = rafale.shake;
        angles[1] += (k * PITCH * (float) (Math.sin(t * 2 * Math.PI * 17) + Math.sin(t * 2 * Math.PI * 11.3)) * 0.5F);
        angles[0] += (k * YAW * (float) (Math.sin(t * 2 * Math.PI * 13.7) + Math.sin(t * 2 * Math.PI * 19.1)) * 0.5F);
        angles[2] += (k * ROLL * (float) (Math.sin(t * 2 * Math.PI * 15.3) + Math.sin(t * 2 * Math.PI * 9.7)) * 0.5F);
    }
}
