package com.nokosse.ultimaratio.mixin;

import com.atsuishio.superbwarfare.client.RenderHelper;
import com.atsuishio.superbwarfare.client.overlay.VehicleMainWeaponHudOverlay;
import com.mojang.blaze3d.vertex.PoseStack;
import com.nokosse.ultimaratio.client.FighterRadarClient;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** While a radar track is picked, the radar's boxes replace SBW's target frames and its orange "name [distance]". */
@Mixin(value = VehicleMainWeaponHudOverlay.class, remap = false)
public abstract class TargetLabelMixin {
    @Redirect(method = "render", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)I"))
    private int ultimaratio$label(GuiGraphics graphics, Font font, String text, int x, int y, int color, boolean shadow) {
        if (color == 0xFFBD7F && FighterRadarClient.pickedTrack() >= 0) {
            return 0;
        }
        return graphics.drawString(font, text, x, y, color, shadow);
    }

    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/atsuishio/superbwarfare/client/RenderHelper;blit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/resources/ResourceLocation;FFFFFFFFF)V"))
    private void ultimaratio$frame(PoseStack pose, ResourceLocation texture, float x, float y, float u, float v,
                                   float width, float height, float textureWidth, float textureHeight, float alpha) {
        if (FighterRadarClient.pickedTrack() < 0 || !texture.getPath().startsWith("textures/overlay/frame/")) {
            RenderHelper.blit(pose, texture, x, y, u, v, width, height, textureWidth, textureHeight, alpha);
        }
    }
}
