package com.nokosse.ultimaratio.client.renderer;

import net.minecraft.client.renderer.entity.EntityRendererProvider;

/** JAS 39E Gripen: the Rafale renderer with its dashboard in the airframe and an F414 nozzle (petals: RafaleRenderer). */
public class Jas39eRenderer extends RafaleRenderer {
    public Jas39eRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    /** Its dashboard is part of the airframe model. */
    @Override
    protected boolean hasCommands() {
        return false;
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
