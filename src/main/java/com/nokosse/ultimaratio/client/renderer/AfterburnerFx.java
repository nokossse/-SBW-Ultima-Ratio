package com.nokosse.ultimaratio.client.renderer;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Afterburner plumes (shaders/core/afterburner). The jet renderers only record where each lit nozzle is; the plumes are
 * drawn once the level is finished, because they bend the picture behind them and are clipped by its depth.
 */
@Mod.EventBusSubscriber(modid = "ultimaratio", bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class AfterburnerFx {
    private record Plume(Matrix4f local, float z, float radius, float throat, float length, float reheat, float heat, float time) {
    }

    /** Keyed per nozzle: an entity rendered twice in a frame keeps the last (world) pose. */
    private static final Map<Integer, Plume> PLUMES = new LinkedHashMap<>();
    private static ShaderInstance shader;
    /** Particle shader of the exhaust smoke (client/SootParticle). */
    public static ShaderInstance sootShader;
    private static RenderTarget scene;

    @SubscribeEvent
    public static void registerShaders(RegisterShadersEvent event) {
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation("ultimaratio", "afterburner"), DefaultVertexFormat.POSITION), s -> shader = s);
            event.registerShader(new ShaderInstance(event.getResourceProvider(),
                    new ResourceLocation("ultimaratio", "soot"), DefaultVertexFormat.PARTICLE), s -> sootShader = s);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        MinecraftForge.EVENT_BUS.addListener(AfterburnerFx::render);
    }

    static void add(int key, Matrix4f local, float z, float radius, float throat, float length, float reheat, float heat, float time) {
        PLUMES.put(key, new Plume(new Matrix4f(local), z, radius, throat, length, reheat, heat, time));
    }

    private static void render(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            PLUMES.clear(); // drop anything recorded by a GUI preview since the last frame
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL || PLUMES.isEmpty() || shader == null) {
            return;
        }
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (scene == null) {
            scene = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
            scene.setFilterMode(GL11.GL_LINEAR);
        } else if (scene.width != main.width || scene.height != main.height) {
            scene.resize(main.width, main.height, Minecraft.ON_OSX);
            scene.setFilterMode(GL11.GL_LINEAR);
        }
        if (main.isStencilEnabled() && !scene.isStencilEnabled()) {
            scene.enableStencil(); // depth formats must match to be copied
        }
        scene.copyDepthFrom(main);

        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.setShader(() -> shader);
        Matrix4f projection = RenderSystem.getProjectionMatrix();
        for (Plume plume : PLUMES.values()) {
            // a fresh copy per plume, so twin nozzles do not paint over each other
            GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, scene.frameBufferId);
            GlStateManager._glBlitFrameBuffer(0, 0, main.width, main.height, 0, 0, scene.width, scene.height,
                    GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
            main.bindWrite(false);

            shader.setSampler("SceneSampler", scene.getColorTextureId());
            shader.setSampler("DepthSampler", scene.getDepthTextureId());
            shader.safeGetUniform("InvProj").set(new Matrix4f(projection).invert());
            shader.safeGetUniform("Local").set(plume.local());
            shader.safeGetUniform("InvLocal").set(new Matrix4f(plume.local()).invert());
            shader.safeGetUniform("Nozzle").set(plume.z(), plume.radius(), plume.length(), plume.reheat());
            shader.safeGetUniform("Throat").set(plume.throat());
            shader.safeGetUniform("Heat").set(plume.heat());
            shader.safeGetUniform("Time").set(plume.time());
            box(plume);
        }
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        PLUMES.clear();
    }

    /** The volume the fragment shader marches through; keep in step with its boxMin / boxMax. */
    private static void box(Plume p) {
        float x = 2.2F * p.radius(), z0 = p.z() - 0.15F, z1 = p.z() + p.length() * 1.8F;
        float[][] corners = {{-x, -x, z0}, {x, -x, z0}, {x, x, z0}, {-x, x, z0}, {-x, -x, z1}, {x, -x, z1}, {x, x, z1}, {-x, x, z1}};
        int[] faces = {0, 3, 2, 1, 4, 5, 6, 7, 0, 1, 5, 4, 2, 3, 7, 6, 1, 2, 6, 5, 0, 4, 7, 3};
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        for (int i : faces) {
            buffer.vertex(corners[i][0], corners[i][1], corners[i][2]).endVertex();
        }
        BufferUploader.drawWithShader(buffer.end());
    }
}
