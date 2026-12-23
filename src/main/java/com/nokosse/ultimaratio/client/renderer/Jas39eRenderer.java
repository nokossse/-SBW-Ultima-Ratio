package com.nokosse.ultimaratio.client.renderer;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;

/** JAS 39E Gripen: the Rafale renderer with its own dashboard and F414 nozzle (petals: RafaleRenderer). */
public class Jas39eRenderer extends RafaleRenderer {
    private static final ResourceLocation COMMANDS =
            new ResourceLocation("ultimaratio", "models/bedrock/vehicle/jas39e_commands.geo.json");
    private static final ResourceLocation COMMANDS_TEXTURE =
            new ResourceLocation("ultimaratio", "textures/bedrock/vehicle/jas39e_commands.png");

    public Jas39eRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    protected ResourceLocation commandsModel() {
        return COMMANDS;
    }

    @Override
    protected ResourceLocation commandsTexture() {
        return COMMANDS_TEXTURE;
    }

    // measured on the geo: exit ring 10 px behind the turbine pivot, inner radius ~5.4 px
    @Override
    protected float nozzleZ() {
        return 0.63F;
    }

    @Override
    protected float nozzleR() {
        return 0.34F;
    }
}
