package com.nokosse.ultimaratio.mixin;

import com.atsuishio.superbwarfare.client.animation.entity.BasicProjectileAnimationInstance;
import com.nokosse.ultimaratio.client.renderer.RafaleRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A missile or bomb still on its pylon keeps its wings folded: its animation never starts, so SBW draws the bind pose. */
@Mixin(value = BasicProjectileAnimationInstance.class, remap = false)
public abstract class BasicProjectileAnimationMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void ultimaratio$folded(CallbackInfo info) {
        if (RafaleRenderer.drawingStore) {
            info.cancel();
        }
    }
}
