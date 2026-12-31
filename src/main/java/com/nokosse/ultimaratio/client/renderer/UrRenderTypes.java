package com.nokosse.ultimaratio.client.renderer;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.Util;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.util.function.Function;

public class UrRenderTypes extends RenderType {
    private UrRenderTypes(String name, VertexFormat format, VertexFormat.Mode mode, int size, boolean crumbling, boolean sort, Runnable setup, Runnable clear) {
        super(name, format, mode, size, crumbling, sort, setup, clear);
    }

    /** Translucent entity quads that never write depth, so glass and HUD planes do not hide what is drawn after them. */
    public static final Function<ResourceLocation, RenderType> GLASS = Util.memoize(texture -> {
        RenderType.CompositeState state = RenderType.CompositeState.builder()
                .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                .setTextureState(new TextureStateShard(texture, false, false))
                .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                .setCullState(NO_CULL)
                .setLightmapState(LIGHTMAP)
                .setOverlayState(OVERLAY)
                .setWriteMaskState(COLOR_WRITE)
                .createCompositeState(true);
        return RenderType.create("ultimaratio_glass", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256, true, true, state);
    });

    /** Same as GLASS for poly meshes, which the baker emits as triangles. */
    public static final Function<ResourceLocation, RenderType> GLASS_POLY = Util.memoize(texture -> {
        RenderType.CompositeState state = RenderType.CompositeState.builder()
                .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_SHADER)
                .setTextureState(new TextureStateShard(texture, false, false))
                .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                .setCullState(NO_CULL)
                .setLightmapState(LIGHTMAP)
                .setOverlayState(OVERLAY)
                .setWriteMaskState(COLOR_WRITE)
                .createCompositeState(true);
        return RenderType.create("ultimaratio_glass_poly", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.TRIANGLES, 256, true, true, state);
    });

    /** Additive full-bright repaint of a bone (loadout screen highlight), quads then the poly meshes' triangles. */
    public static final Function<ResourceLocation, RenderType> GLOW = Util.memoize(texture -> glow(texture, VertexFormat.Mode.QUADS));
    public static final Function<ResourceLocation, RenderType> GLOW_POLY = Util.memoize(texture -> glow(texture, VertexFormat.Mode.TRIANGLES));

    private static RenderType glow(ResourceLocation texture, VertexFormat.Mode mode) {
        RenderType.CompositeState state = RenderType.CompositeState.builder()
                .setShaderState(RENDERTYPE_EYES_SHADER)
                .setTextureState(new TextureStateShard(texture, false, false))
                .setTransparencyState(ADDITIVE_TRANSPARENCY)
                .setWriteMaskState(COLOR_WRITE)
                .createCompositeState(false);
        return RenderType.create("ultimaratio_glow_" + mode.name(), DefaultVertexFormat.NEW_ENTITY, mode, 256, false, false, state);
    }

    /**
     * A lit screen: the texture exactly as it is, whatever the sun, the night or the angle (even the "emissive" entity type
     * still shades by the face's direction). The eyes shader does that; here it replaces the picture instead of adding to it.
     */
    public static final Function<ResourceLocation, RenderType> SCREEN = Util.memoize(texture -> {
        RenderType.CompositeState state = RenderType.CompositeState.builder()
                .setShaderState(RENDERTYPE_EYES_SHADER)
                .setTextureState(new TextureStateShard(texture, false, false))
                .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                .createCompositeState(false);
        return RenderType.create("ultimaratio_screen", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256, false, false, state);
    });

    /** A HUD picture floating in its glass: full bright, see-through where empty, filtered soft, no depth written. */
    public static final Function<ResourceLocation, RenderType> HUD = Util.memoize(texture -> {
        RenderType.CompositeState state = RenderType.CompositeState.builder()
                .setShaderState(RENDERTYPE_EYES_SHADER)
                .setTextureState(new TextureStateShard(texture, true, false))
                .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                .setWriteMaskState(COLOR_WRITE)
                .createCompositeState(false);
        return RenderType.create("ultimaratio_hud", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 256, false, true, state);
    });
}
