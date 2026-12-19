package com.nokosse.ultimaratio.mixin;

import com.nokosse.ultimaratio.client.CannonSmokeClient;
import com.nokosse.ultimaratio.client.RafaleCameraShake;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Jet camera trembles (afterburner, 30 mm cannon), added once the camera is set up, where 1.20.1 posted
 * ComputeCameraAngles. NeoForge 1.21.1 posts it inside Camera.setup, before SBW's CameraMixin replaces the angles of
 * every vehicle seat with a camera: written to the event, the tremble never reached the screen in a jet.
 */
@Mixin(GameRenderer.class)
public abstract class CameraShakeMixin {
    @Inject(method = "renderLevel", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/Camera;setup(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;ZZF)V"))
    private void ultimaratio$shake(DeltaTracker delta, CallbackInfo ci) {
        Camera camera = ((GameRenderer) (Object) this).getMainCamera();
        float[] angles = {camera.getYRot(), camera.getXRot(), camera.getRoll()};
        float partialTick = camera.getPartialTickTime();
        RafaleCameraShake.shake(angles, partialTick);
        CannonSmokeClient.shakeCamera(angles, partialTick);
        if (angles[0] != camera.getYRot() || angles[1] != camera.getXRot() || angles[2] != camera.getRoll()) {
            ((CameraInvoker) camera).ultimaratio$setRotation(angles[0], angles[1], angles[2]);
        }
    }
}
