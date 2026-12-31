package com.nokosse.ultimaratio.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.nokosse.ultimaratio.client.renderer.AfterburnerFx;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Minecraft's round campfire smoke (the big_smoke_* sprites, as behind the cannon), thinned into a jet's faint exhaust haze. */
class SootParticle extends TextureSheetParticle {
    /** Translucent like vanilla's, but writes no depth: the afterburner, drawn later, must not be cut off by it. */
    private static final ParticleRenderType SHEET = new ParticleRenderType() {
        @Override
        public void begin(BufferBuilder buffer, TextureManager textures) {
            RenderSystem.depthMask(false);
            RenderSystem.setShader(() -> AfterburnerFx.sootShader);
            RenderSystem.setShaderTexture(0, TextureAtlas.LOCATION_PARTICLES);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
        }

        @Override
        public void end(Tesselator tesselator) {
            tesselator.end();
            RenderSystem.depthMask(true);
        }
    };

    private final float opacity;

    SootParticle(ClientLevel level, double x, double y, double z, float strength) {
        super(level, x, y, z);
        this.xd = (this.random.nextFloat() - 0.5F) * 0.02F;
        this.yd = (this.random.nextFloat() - 0.3F) * 0.015F;
        this.zd = (this.random.nextFloat() - 0.5F) * 0.02F;
        this.hasPhysics = false;
        this.lifetime = 40 + this.random.nextInt(16);
        this.opacity = 0.16F * strength;
        // a pale, barely grey-brown haze
        float grey = 0.68F + 0.08F * this.random.nextFloat();
        this.setColor(grey * 1.03F, grey, grey * 0.96F);
        this.roll = this.oRoll = this.random.nextFloat() * Mth.TWO_PI;
        this.quadSize = 0.85F + 0.25F * this.random.nextFloat();
        this.setSprite(((TextureAtlas) Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES))
                .getSprite(new ResourceLocation("minecraft", "big_smoke_" + this.random.nextInt(12))));
        this.look();
    }

    @Override
    public void tick() {
        super.tick();
        if (this.isAlive()) {
            this.look();
        }
    }

    private void look() {
        // invisible for the first 0.3 s, then fading in: the haze only shows far behind the jet
        this.alpha = this.opacity * (1F - (float) this.age / this.lifetime) * Mth.clamp((this.age - 6) / 10F, 0F, 1F);
    }

    @Override
    public float getQuadSize(float partialTick) {
        float t = Mth.clamp((this.age + partialTick) / this.lifetime, 0F, 1F);
        return this.quadSize * (1F + 2F * Mth.sqrt(t));
    }

    @Override
    public ParticleRenderType getRenderType() {
        return SHEET;
    }
}
