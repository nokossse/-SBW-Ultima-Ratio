package com.nokosse.ultimaratio.client;

import com.atsuishio.superbwarfare.resource.model.ProjectileModelReloadListener;
import com.github.mcmodderanchor.simplebedrockmodel.v1.client.renderer.BedrockModelRenderTypes;
import com.github.mcmodderanchor.simplebedrockmodel.v2.common.model.baked.BakedBedrockModel;
import com.github.mcmodderanchor.simplebedrockmodel.v2.common.model.runtime.BakedModelInstance;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** The jamming pod in the hand, held upright like the GO12; the inventory shows the flat icon (models/item json). */
public final class JammingPodItemClient {
    private static final ResourceLocation MODEL =
            new ResourceLocation("ultimaratio", "models/bedrock/projectile/ew_jamming_pod.geo.json");
    private static final ResourceLocation TEXTURE =
            new ResourceLocation("ultimaratio", "textures/bedrock/projectile/ew_jamming_pod.png");
    /** 5.48 blocks long in the model: as tall as the folded GO12 in the hand. MIDDLE: from the model's origin to its middle. */
    private static final float SCALE = 0.3F, MIDDLE = 2.73F;

    private static BlockEntityWithoutLevelRenderer renderer;
    private static BakedBedrockModel baked;
    private static BakedModelInstance instance;

    /** Built on first use: the renderer needs the client's block entity dispatcher and model set, which exist by then. */
    public static BlockEntityWithoutLevelRenderer renderer() {
        if (renderer == null) {
            renderer = new BlockEntityWithoutLevelRenderer(
                    Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels()) {
                @Override
                public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack poseStack,
                                         MultiBufferSource buffer, int light, int overlay) {
                    BakedBedrockModel model = ProjectileModelReloadListener.INSTANCE.getModel(MODEL);
                    if (model == null) return;
                    if (model != baked) { // first use, or the resources were reloaded
                        baked = model;
                        instance = model.createInstance();
                    }
                    poseStack.pushPose();
                    poseStack.translate(0.5F, 0.5F, 0.5F);
                    poseStack.scale(SCALE, SCALE, SCALE);
                    poseStack.mulPose(Axis.XP.rotationDegrees(90)); // nose (-z) up
                    poseStack.translate(0, 0, MIDDLE);
                    instance.renderToBuffer(poseStack, buffer, RenderType.entityCutout(TEXTURE),
                            BedrockModelRenderTypes.polyMeshCutout(TEXTURE), light, OverlayTexture.NO_OVERLAY);
                    poseStack.popPose();
                }
            };
        }
        return renderer;
    }

    private JammingPodItemClient() {
    }
}
