package com.nokosse.ultimaratio.client;

import com.atsuishio.superbwarfare.data.gun.GunProp;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.event.ClientEventHandler;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.nokosse.ultimaratio.UltimaRatio;
import com.nokosse.ultimaratio.entity.RafaleEntity;
import com.nokosse.ultimaratio.init.ModEntities;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The pilot's HUD of the jets with a combiner glass (Gripen, Rafale), drawn into a picture that RafaleRenderer shows on the
 * glass (bone move_hud_display) in place of SBW's full-screen one. Attitude symbols are conformal: a world direction is
 * drawn where the eye sees it through the glass.
 */
@Mod.EventBusSubscriber(modid = UltimaRatio.MODID, value = Dist.CLIENT)
public class JetHud {
    public static final ResourceLocation TEXTURE = new ResourceLocation(UltimaRatio.MODID, "jet_hud");
    /** Picture units across the glass, and pixels per unit. */
    private static final int SIZE = 200, SCALE = 3;
    /** The nose axis crosses the middle of the glass: CameraPos puts the eye level with it (both jets' vehicle JSON). */
    private static final float MID = SIZE / 2F;

    /** Pale phosphor green, not SBW's saturated one. */
    private static final int COLOR = 0xA6F2B4;

    private static RenderTarget target;
    /** The glass's height in units (its width is SIZE), and units per unit of tangent: eye to glass distance over its width. */
    private static float height, focal;

    /** One frame's symbols: lines as x0, y0, x1, y1 and texts. */
    private record Label(String text, float x, float y) {
    }

    private static final List<float[]> LINES = new ArrayList<>();
    private static final List<Label> LABELS = new ArrayList<>();

    /** The jet this client pilots if it has a HUD glass, else null. */
    private static VehicleEntity jet() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof VehicleEntity jet && jet.getFirstPassenger() == player
                && (jet.getType() == ModEntities.JAS39E.get() || jet.getType() == ModEntities.RAFALE_C.get()) ? jet : null;
    }

    /** Whether the glass takes SBW's HUD's place: cockpit view, except thermal (no glass) and aiming (no cockpit in view). */
    public static boolean replacesScreenHud() {
        return jet() != null && Minecraft.getInstance().options.getCameraType().isFirstPerson()
                && !ClientEventHandler.activeThermalImaging && !ClientEventHandler.zoomVehicle;
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        VehicleEntity jet = event.phase == TickEvent.Phase.START ? jet() : null;
        if (jet == null) {
            return;
        }
        if (target == null) {
            target = new TextureTarget(SIZE * SCALE, SIZE * SCALE, false, Minecraft.ON_OSX);
            Minecraft.getInstance().getTextureManager().register(TEXTURE, new AbstractTexture() {
                @Override
                public int getId() {
                    return target.getColorTextureId();
                }

                @Override
                public void releaseId() {
                }

                @Override
                public void load(ResourceManager manager) {
                }
            });
        }
        // from the geo: the Gripen's glass is 3.6 x 3.2 px, 6.63 px from the eye; the Rafale's 3 x 3, 7 px
        boolean gripen = jet.getType() == ModEntities.JAS39E.get();
        height = gripen ? SIZE * 3.2F / 3.6F : SIZE;
        focal = gripen ? 368F : 467F;
        LINES.clear();
        LABELS.clear();
        // engine off: the glass stays clear; it lights the moment the engine has power
        if (((RafaleEntity) jet).engineSoundOn()) {
            symbols(jet, event.renderTickTime);
        }
        paint(COLOR);
    }

    private static void symbols(VehicleEntity jet, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        var player = mc.player;
        Matrix4d toLocal = jet.getVehicleTransform(partialTick).invert();
        float yaw = jet.getViewYRot(partialTick);

        // everything stays well inside the edges: the glass frame and the dashboard hide its border
        // heading tape, 2 units a degree
        float heading = Mth.positiveModulo(yaw + 180F, 360F);
        for (int deg = Mth.ceil((heading - 20F) / 5F) * 5; deg <= heading + 20F; deg += 5) {
            float x = MID + (deg - heading) * 2F;
            line(x, 31, x, deg % 10 == 0 ? 27 : 29);
            if (deg % 10 == 0) {
                label(String.format(Locale.ROOT, "%02d", Math.floorMod(deg, 360) / 10), x - 6, 18);
            }
        }
        line(MID, 33, MID - 3, 37);
        line(MID, 33, MID + 3, 37);

        // speed and altitude, with mach, G and climb under them
        double speed = jet.getAbsoluteSpeed() * 72;
        Vec3 motion = jet.getDeltaMovement();
        box(32, height / 2 - 6, 32);
        label(String.format(Locale.ROOT, "%.0f", speed), 35, height / 2 - 4);
        box(136, height / 2 - 6, 32);
        label(String.format(Locale.ROOT, "%.0f", jet.getY()), 139, height / 2 - 4);
        label(String.format(Locale.ROOT, "M %.2f", speed / 1235), 32, height / 2 + 10);
        label(String.format(Locale.ROOT, "G %.1f", ((RafaleEntity) jet).gForce()), 32, height / 2 + 20);
        label(String.format(Locale.ROOT, "%+.0f", motion.y * 20), 139, height / 2 + 10);

        label(String.format(Locale.ROOT, "THR %.0f", jet.getPower() * 100), 32, height - 40);
        int heat = jet.getWeaponHeat(player);
        if (heat > 0) {
            label("HEAT " + heat, 32, height - 50);
        }
        if (jet.hasDecoy()) {
            String flares = "FLR " + (jet.getDecoyCount() > 0 ? String.valueOf(jet.getDecoyCount()) : "--");
            label(flares, 168 - mc.font.width(flares), height - 40);
        }
        if (jet.hasEnergyStorage() && jet.getEnergy() < 0.2 * jet.getMaxEnergy()) {
            String power = jet.getEnergy() < 0.02 * jet.getMaxEnergy() ? "NO POWER" : "LOW POWER";
            label(power, MID - mc.font.width(power) / 2F, height - 50);
        }

        // pitch ladder: horizon (wider, labelled 0) and every 5 degrees, along the jet's heading; below the horizon dashed
        Vec3 ahead = Vec3.directionFromRotation(0, yaw), side = Vec3.directionFromRotation(0, yaw + 90F);
        for (int deg = -90; deg <= 90; deg += 5) {
            for (int s = -1; s <= 1; s += 2) {
                float[] in = project(toLocal, ladder(ahead, side, deg, s * 1.8));
                float[] out = project(toLocal, ladder(ahead, side, deg, s * (deg == 0 ? 5.2 : deg % 10 == 0 ? 4.5 : 3.2)));
                if (in == null || out == null || !inLadder(in) || !inLadder(out)) {
                    continue;
                }
                if (deg < 0) {
                    float dx = (out[0] - in[0]) / 5, dy = (out[1] - in[1]) / 5;
                    for (int i = 0; i < 5; i += 2) {
                        line(in[0] + dx * i, in[1] + dy * i, in[0] + dx * (i + 1), in[1] + dy * (i + 1));
                    }
                } else {
                    line(in[0], in[1], out[0], out[1]);
                }
                if (s > 0) {
                    label(Integer.toString(deg), out[0] + 2, out[1] - 4);
                }
            }
        }

        // bank scale under the centre: ticks at 0, 10, 20, 30 and 45 degrees, the pointer turns with the roll
        for (int deg : new int[]{-45, -30, -20, -10, 0, 10, 20, 30, 45}) {
            arm(deg, deg % 30 == 0 ? 38 : 41, 44);
        }
        float roll = Mth.clamp(jet.getRoll(partialTick), -45F, 45F);
        float[] tip = polar(roll, 37), left = polar(roll - 4, 31), right = polar(roll + 4, 31);
        line(tip[0], tip[1], left[0], left[1]);
        line(tip[0], tip[1], right[0], right[1]);
        line(left[0], left[1], right[0], right[1]);

        // where the nose points, "-W-": what the pitch ladder is read against
        float[] nose = project(toLocal, jet.getViewVector(partialTick));
        if (inside(nose)) {
            float x = nose[0], y = nose[1];
            line(x - 14, y, x - 6, y);
            line(x - 6, y, x - 3, y + 4);
            line(x - 3, y + 4, x, y);
            line(x, y, x + 3, y + 4);
            line(x + 3, y + 4, x + 6, y);
            line(x + 6, y, x + 14, y);
        }

        // flight path marker
        if (speed > 20) {
            float[] p = project(toLocal, motion);
            if (inside(p)) {
                circle(p[0], p[1], 3);
                line(p[0] - 8, p[1], p[0] - 3, p[1]);
                line(p[0] + 3, p[1], p[0] + 8, p[1]);
                line(p[0], p[1] - 6, p[0], p[1] - 3);
            }
        }

        var gun = jet.getGunData(player);
        if (gun == null) {
            return;
        }
        String crosshair = gun.get(GunProp.CROSSHAIR);
        boolean bomb = "@AirBomb".equals(crosshair);
        Vec3 aim = jet.getShootDirectionForHud(player, partialTick);
        if (bomb) {
            Vec3 hit = ClientEventHandler.bombHitPosO.lerp(ClientEventHandler.bombHitPos, partialTick);
            aim = hit.subtract(mc.gameRenderer.getMainCamera().getPosition());
        }
        float[] p = project(toLocal, aim);
        if (inside(p)) {
            if ("@AirCraftMissile".equals(crosshair)) {
                circle(p[0], p[1], 24);
            } else {
                circle(p[0], p[1], bomb ? 5 : 9);
                line(p[0] - 1, p[1], p[0] + 1, p[1]);
            }
        }
        // cut to the glass: SBW's weapon line can be wider
        String weapon = mc.font.plainSubstrByWidth(jet.firstPersonAmmoComponent(gun, player).getString(), 136);
        label(weapon, MID - mc.font.width(weapon) / 2F, height - 28);
    }

    /** The point {@code radius} units from the centre, {@code degrees} clockwise from straight down. */
    private static float[] polar(float degrees, float radius) {
        float a = degrees * Mth.DEG_TO_RAD;
        return new float[]{MID - radius * Mth.sin(a), height / 2 + radius * Mth.cos(a)};
    }

    private static void arm(float degrees, float from, float to) {
        float[] a = polar(degrees, from), b = polar(degrees, to);
        line(a[0], a[1], b[0], b[1]);
    }

    /** The world direction {@code pitch} degrees up, {@code azimuth} degrees right of the heading. */
    private static Vec3 ladder(Vec3 ahead, Vec3 side, double pitch, double azimuth) {
        double a = Math.toRadians(azimuth), e = Math.toRadians(pitch);
        return ahead.scale(Math.cos(a)).add(side.scale(Math.sin(a))).scale(Math.cos(e)).add(0, Math.sin(e), 0);
    }

    /** Where a world direction shows on the glass, null behind it. The vehicle frame is x left, y up, z forward. */
    private static float[] project(Matrix4d toLocal, Vec3 direction) {
        Vector3d d = toLocal.transformDirection(new Vector3d(direction.x, direction.y, direction.z));
        if (d.z <= 0.2 * d.length()) {
            return null;
        }
        return new float[]{(float) (MID - d.x / d.z * focal), (float) (height / 2 - d.y / d.z * focal)};
    }

    private static boolean inside(float[] p) {
        return p != null && p[0] > 24 && p[0] < 176 && p[1] > 20 && p[1] < height - 16;
    }

    /** Between the heading tape, the side readouts and the bottom lines. */
    private static boolean inLadder(float[] p) {
        return p[0] > 66 && p[0] < 134 && p[1] > 38 && p[1] < height - 44;
    }

    private static void line(float x0, float y0, float x1, float y1) {
        LINES.add(new float[]{x0, y0, x1, y1});
    }

    private static void label(String text, float x, float y) {
        LABELS.add(new Label(text, x, y));
    }

    private static void box(float x, float y, float w) {
        line(x, y, x + w, y);
        line(x, y + 12, x + w, y + 12);
        line(x, y, x, y + 12);
        line(x + w, y, x + w, y + 12);
    }

    private static void circle(float x, float y, float r) {
        for (int i = 0; i < 16; i++) {
            float a = i * Mth.TWO_PI / 16, b = (i + 1) * Mth.TWO_PI / 16;
            line(x + r * Mth.cos(a), y + r * Mth.sin(a), x + r * Mth.cos(b), y + r * Mth.sin(b));
        }
    }

    /** Draws the symbols into the picture: a faint spread copy first (the glow in the glass), then sharp. */
    private static void paint(int color) {
        Minecraft mc = Minecraft.getInstance();
        RenderSystem.backupProjectionMatrix();
        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        modelView.setIdentity();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.disableCull();
        RenderSystem.disableDepthTest();
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        // clear to the symbols' colour at alpha 0, so filtered edges do not darken
        target.setClearColor((color >> 16) / 255F, (color >> 8 & 255) / 255F, (color & 255) / 255F, 0F);
        target.clear(Minecraft.ON_OSX);
        target.bindWrite(true);
        // image coordinates, row 0 at the top of the glass (like the radar pictures)
        RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, SIZE, 0, height, -1000, 1000), VertexSorting.ORTHOGRAPHIC_Z);

        GuiGraphics graphics = new GuiGraphics(mc, mc.renderBuffers().bufferSource());
        Font font = mc.font;
        float[][] glow = {{-1.4F, 0}, {1.4F, 0}, {0, -1.4F}, {0, 1.4F}, {-1, -1}, {1, 1}, {-1, 1}, {1, -1}};
        for (float[] o : glow) {
            pass(graphics, font, o[0], o[1], 0x1C000000 | color);
        }
        pass(graphics, font, 0, 0, 0xE6000000 | color);

        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
        modelView.popPose();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.restoreProjectionMatrix();
        mc.getMainRenderTarget().bindWrite(true);
    }

    private static void pass(GuiGraphics graphics, Font font, float dx, float dy, int argb) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        // the picture keeps the alpha of what is drawn
        RenderSystem.blendFuncSeparate(770, 771, 1, 771);
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (float[] l : LINES) {
            float x = l[2] - l[0], y = l[3] - l[1], length = Mth.sqrt(x * x + y * y);
            if (length < 0.01F) {
                continue;
            }
            // half a unit each side
            float nx = -y / length / 2, ny = x / length / 2;
            buffer.vertex(l[0] + dx + nx, l[1] + dy + ny, 0).color(argb).endVertex();
            buffer.vertex(l[0] + dx - nx, l[1] + dy - ny, 0).color(argb).endVertex();
            buffer.vertex(l[2] + dx - nx, l[3] + dy - ny, 0).color(argb).endVertex();
            buffer.vertex(l[2] + dx + nx, l[3] + dy + ny, 0).color(argb).endVertex();
        }
        BufferUploader.drawWithShader(buffer.end());
        graphics.pose().pushPose();
        graphics.pose().translate(dx, dy, 0);
        for (Label label : LABELS) {
            graphics.drawString(font, label.text(), (int) label.x(), (int) label.y(), argb, false);
        }
        graphics.flush();
        graphics.pose().popPose();
    }
}
