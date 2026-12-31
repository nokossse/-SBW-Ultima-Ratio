package com.nokosse.ultimaratio.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.nokosse.ultimaratio.UltimaRatio;
import com.nokosse.ultimaratio.entity.GLoad;
import com.nokosse.ultimaratio.entity.RafaleEntity;
import com.nokosse.ultimaratio.init.ModSounds;
import com.nokosse.ultimaratio.mixin.ChannelAccessor;
import com.nokosse.ultimaratio.mixin.SoundEngineAccessor;
import com.nokosse.ultimaratio.mixin.SoundManagerAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.EXTEfx;

/** The jet pilot under G: sight tunnelling in an oval, heavy breathing, and a muffled world during G-LOC. */
@Mod.EventBusSubscriber(modid = UltimaRatio.MODID, value = Dist.CLIENT)
public class GForceOverlay {
    private static final int SEGMENTS = 48;
    /** Oval's height over its width, against the screen's own shape. */
    private static final float SQUASH = 0.75F;

    private static int nextBreath;
    /** 0 clear .. 1 fully muffled. */
    private static float muffle;
    private static int lowPass;
    /** The dose the screen shows: it follows the pilot's, slowly on the way down so coming round is a fade. */
    private static float shown, shownBefore;
    private static int outTicks;

    /** The jet this client pilots, else null. */
    private static RafaleEntity jet() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof RafaleEntity jet && jet.getFirstPassenger() == player
                ? jet : null;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || mc.isPaused()) {
            return;
        }
        RafaleEntity jet = jet();
        float dose = jet == null ? 0F : jet.gDose();
        outTicks = dose >= 1F ? outTicks + 1 : 0;
        shownBefore = shown;
        // out of the jet: clear at once. Waking (1 -> 0.65) takes about two seconds
        shown = jet == null ? 0F : Mth.approach(shown, dose, dose > shown ? 0.05F : 0.008F);
        if (nextBreath > 0) {
            nextBreath--;
        } else if (dose > GLoad.GREY) {
            mc.getSoundManager().play(SimpleSoundInstance.forLocalAmbience(ModSounds.G_BREATH.get(),
                    0.95F + 0.1F * (float) Math.random(), 0.25F + 0.2F * dose));
            // faster as the sight closes: a breath every 3.5 s down to 2.5 s
            nextBreath = Math.round(90 - 40 * dose);
        }
        float before = muffle;
        // gone in half a second, back over two
        muffle = Mth.approach(muffle, dose >= 1F ? 1F : 0F, dose >= 1F ? 0.1F : 0.025F);
        if (muffle > 0F || before > 0F) {
            muffleAll(muffle);
        }
    }

    /** OpenAL low-pass on every playing sound but the pilot's own breathing, in any camera view. */
    private static void muffleAll(float amount) {
        var engine = ((SoundManagerAccessor) Minecraft.getInstance().getSoundManager()).ultimaratio$soundEngine();
        ((SoundEngineAccessor) engine).ultimaratio$instanceToChannel().forEach((sound, handle) -> {
            if (sound.getLocation().equals(ModSounds.G_BREATH.getId())) {
                return;
            }
            handle.execute(channel -> {
                if (!EXTEfx.alIsFilter(lowPass)) {
                    lowPass = EXTEfx.alGenFilters();
                    EXTEfx.alFilteri(lowPass, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
                }
                EXTEfx.alFilterf(lowPass, EXTEfx.AL_LOWPASS_GAIN, 1F - 0.6F * amount);
                EXTEfx.alFilterf(lowPass, EXTEfx.AL_LOWPASS_GAINHF, 1F - 0.97F * amount);
                AL10.alSourcei(((ChannelAccessor) channel).ultimaratio$source(), EXTEfx.AL_DIRECT_FILTER,
                        amount > 0F ? lowPass : EXTEfx.AL_FILTER_NULL);
            });
        });
    }

    @SubscribeEvent
    public static void onGui(RenderGuiEvent.Post event) {
        RafaleEntity jet = jet();
        if (jet == null) {
            return;
        }
        float dose = Mth.lerp(event.getPartialTick(), shownBefore, shown);
        float grey = Mth.clamp((dose - GLoad.GREY) / (1F - GLoad.GREY), 0F, 1F);
        if (grey > 0F) {
            sight(event.getGuiGraphics(), grey);
        }
        if (jet.gDose() >= 1F) {
            recoveryBar(event.getGuiGraphics());
        }
    }

    /** During G-LOC only: how far the pilot is from coming round, where the hidden hotbar sits. */
    private static void recoveryBar(GuiGraphics gui) {
        int x = gui.guiWidth() / 2, y = gui.guiHeight() - 14;
        float done = Math.min(1F, outTicks / (float) GLoad.KNOCKOUT_TICKS);
        gui.fill(x - 92, y - 1, x + 92, y + 4, 0x80FFFFFF);
        gui.fill(x - 91, y, x + 91, y + 3, 0xFF000000);
        gui.fill(x - 91, y, x - 91 + Math.round(182 * done), y + 3, 0xFFFFFFFF);
    }

    private static void sight(GuiGraphics gui, float grey) {
        int width = gui.guiWidth(), height = gui.guiHeight();
        float halfW = width / 2F, halfH = height / 2F;
        // horizontal radius of the oval going through the screen's corners
        float corner = Mth.sqrt(halfW * halfW + halfH * halfH / (SQUASH * SQUASH));
        // the clear oval closes down to a small window that never shuts, soft over 40 %
        float inner = corner * (1F - 0.82F * grey), outer = inner + corner * 0.4F;
        int edge = Math.round(250 * Math.min(1F, grey * 2F));
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        Matrix4f pose = gui.pose().last().pose();
        ring(pose, halfW, halfH, inner, 0, outer, edge);
        ring(pose, halfW, halfH, outer, edge, corner * 2F, edge);
        RenderSystem.enableCull();
        // the middle dims too, but some sight is always left
        gui.fill(0, 0, width, height, Math.round(170 * grey * grey) << 24);
    }

    private static void ring(Matrix4f pose, float x, float y, float r0, int a0, float r1, int a1) {
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= SEGMENTS; i++) {
            float angle = Mth.TWO_PI * i / SEGMENTS;
            float cos = Mth.cos(angle), sin = Mth.sin(angle);
            buffer.vertex(pose, x + cos * r0, y + sin * r0 * SQUASH, 0).color(0, 0, 0, a0).endVertex();
            buffer.vertex(pose, x + cos * r1, y + sin * r1 * SQUASH, 0).color(0, 0, 0, a1).endVertex();
        }
        Tesselator.getInstance().end();
    }
}
