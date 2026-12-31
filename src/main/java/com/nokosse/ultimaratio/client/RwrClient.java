package com.nokosse.ultimaratio.client;

import com.atsuishio.superbwarfare.data.gun.GunProp;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.nokosse.ultimaratio.UltimaRatio;
import com.nokosse.ultimaratio.entity.Rwr;
import com.nokosse.ultimaratio.init.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Radar warning receiver, client side, after War Thunder's: a chirp for each new radar that is not a friend, the track and
 * launch tones, and the scope: bearing only, no range; the graver the threat, the nearer the centre; a diamond on the
 * primary threat, an arc over a new one, TRACK and LAUNCH. Drawn by FighterRadarClient on its screen.
 */
@Mod.EventBusSubscriber(modid = UltimaRatio.MODID, value = Dist.CLIENT)
public final class RwrClient {
    private static final String[] SYMBOLS = {"U", "EW", "AI", "SAM"};
    /** Ring of each kind, as a share of the scope's radius (Rwr kinds: unknown, early warning, airborne, SAM). */
    private static final float[] RINGS = {0.8F, 0.8F, 0.55F, 0.35F};
    /** An emitter is "new" this long after it first lit the aircraft up. */
    private static final int NEW_TICKS = 60;

    /** Projectile of the AGM-88 HARM. */
    public static final String ARM = "ultimaratio:agm_88";

    private static List<Rwr.Emitter> emitters = List.of();
    private static List<Rwr.Ground> grounds = List.of();
    private static long receivedAt;
    /** Game time each emitter (by key) was first seen; forgotten once it is gone. */
    private static final Map<Integer, Long> firstSeen = new HashMap<>();
    private static byte warning;
    private static Alarm alarm;
    /** Middle and inner circles, as shares of the outer one. */
    private static final float MIDDLE = 0.76F, INNER = 0.27F;
    /**
     * HUD background (there is no screen behind the picture): the cockpit's colours already mixed, in one layer each,
     * because a disc drawn over another here replaces its alpha instead of adding to it.
     */
    static final int BACKING = 0xD00A160C;
    /** The scope's face, black and see-through: over the sky (HUD, drawn at 75%) and over the cockpit screen. */
    private static final int HUD_FACE = 0xA0000000, SCREEN_FACE = 0x70000000;
    /** Own aircraft, nose up, in 128ths of the screen. */
    private static final float[][] DELTA = {{0, -10}, {1.3F, -6.5F}, {1.3F, -2.5F}, {8.5F, 5.5F}, {8.5F, 7}, {1.5F, 7},
            {1.5F, 9}, {-1.5F, 9}, {-1.5F, 7}, {-8.5F, 7}, {-8.5F, 5.5F}, {-1.3F, -2.5F}, {-1.3F, -6.5F}};

    private RwrClient() {
    }

    public static void setEmitters(List<Rwr.Emitter> list, List<Rwr.Ground> ground, byte state) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        long now = level.getGameTime();
        emitters = list;
        grounds = ground;
        receivedAt = now;
        warning = state;
        // one chirp per new radar, as in War Thunder
        if (list.stream().anyMatch(e -> !firstSeen.containsKey(e.key()))) {
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(ModSounds.RWR_APPEAR_ON_RADAR.get(), 1F));
        }
        firstSeen.keySet().removeIf(key -> list.stream().noneMatch(e -> e.key() == key));
        list.forEach(e -> firstSeen.putIfAbsent(e.key(), now));
    }

    /** The aircraft or helicopter this client rides, any seat, or null. */
    public static VehicleEntity aircraft() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getRootVehicle() instanceof VehicleEntity v && Rwr.fitted(v) ? v : null;
    }

    /** What the server last sent, unless it went quiet (the player got out, changed dimension). */
    private static List<Rwr.Emitter> live() {
        return isFresh() ? emitters : List.of();
    }

    /** Ground radars transmitting within the anti-radiation missile's reach (ArmClient). */
    static List<Rwr.Ground> grounds() {
        return isFresh() ? grounds : List.of();
    }

    private static boolean isFresh() {
        var level = Minecraft.getInstance().level;
        return level != null && level.getGameTime() - receivedAt <= 20 && aircraft() != null;
    }

    /** TRACK or LAUNCH (Rwr), else NONE. */
    private static byte warning() {
        return isFresh() ? warning : Rwr.NONE;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        var minecraft = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.END || minecraft.level == null || minecraft.isPaused()) {
            return;
        }
        byte now = warning();
        if (now != Rwr.NONE && (alarm == null || alarm.warning != now || !minecraft.getSoundManager().isActive(alarm))) {
            alarm = new Alarm(now);
            minecraft.getSoundManager().play(alarm);
        }
    }

    /** The track or launch tone, looping for as long as that warning stands. */
    private static final class Alarm extends AbstractTickableSoundInstance {
        private final byte warning;

        Alarm(byte warning) {
            super((warning == Rwr.LAUNCH ? ModSounds.RWR_LAUNCH : ModSounds.RWR_TRACK).get(), SoundSource.MASTER, RandomSource.create());
            this.warning = warning;
            this.looping = true;
            this.delay = 0;
            this.relative = true;
            this.attenuation = Attenuation.NONE;
        }

        @Override
        public void tick() {
            if (RwrClient.warning() != this.warning) {
                this.stop();
            }
        }
    }

    /** The scope, {@code size} px square, nose up; {@code yaw} is the aircraft's Minecraft yaw. */
    static void draw(int size, Vec3 at, float yaw, long now, boolean hud, float boot) {
        float ui = size / 128F, mid = size / 2F, cy = mid, radius = 56 * ui;
        int green = FighterRadarClient.GREEN, line = 0xC0000000 | green & 0xFFFFFF;
        List<Rwr.Emitter> list = live();
        byte warn = warning();

        // primary threat: the gravest kind, then the nearest
        Rwr.Emitter primary = null;
        for (var e : list) {
            if (primary == null || e.kind() > primary.kind()
                    || e.kind() == primary.kind() && distance(at, e) < distance(at, primary)) {
                primary = e;
            }
        }

        var radar = aircraft() instanceof com.nokosse.ultimaratio.entity.RadarCarrier r && r.ultimaratio$hasRadar() ? r : null;
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        // warming up: its own start-up; off: like the radar's screen, the frame and "RWR OFF"
        boolean booting = radar != null && radar.ultimaratio$radarWarming() && boot >= 0;
        if (booting || radar != null && !radar.ultimaratio$radarOn()) {
            if (booting) {
                boot(buffer, size, boot, hud);
            }
            if (!hud) {
                frame(buffer, size);
            }
            BufferUploader.drawWithShader(buffer.end());
            var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
            FogRenderer.setupNoFog();
            if (!booting) {
                FighterRadarClient.text(buffers, "RWR OFF", 6 * ui, 6 * ui, ui);
            } else if (boot < 0.9F || now / 4 % 2 == 0) {
                String step = boot < 0.6F ? "RWR BIT" : boot < 0.9F ? "THREAT LIB" : "RWR READY";
                FighterRadarClient.text(buffers, step, 4 * ui, size - 11 * ui, ui);
                String percent = (int) (boot * 100) + "%";
                FighterRadarClient.text(buffers, percent, size - 4 * ui - Minecraft.getInstance().font.width(percent) * ui, 3 * ui, ui);
            }
            buffers.endBatch();
            return;
        }
        face(buffer, mid, cy, radius, hud);
        circle(buffer, mid, cy, radius, line);
        circle(buffer, mid, cy, radius * MIDDLE, line);
        circle(buffer, mid, cy, radius * INNER, line);
        // cut in 12: a dark tick every 30 degrees, inside the outer circle and outside the middle one
        for (int deg = 0; deg < 360; deg += 30) {
            float s = Mth.sin(deg * Mth.DEG_TO_RAD), c = Mth.cos(deg * Mth.DEG_TO_RAD);
            for (float[] span : new float[][]{{radius - 5 * ui, radius}, {radius * MIDDLE, radius * MIDDLE + 4 * ui}}) {
                FighterRadarClient.line(buffer, mid + span[0] * s, cy - span[0] * c, mid + span[1] * s, cy - span[1] * c, green);
            }
        }
        // own aircraft: a generic delta wing
        delta(buffer, mid, cy, ui, green);
        for (var e : list) {
            float x = x(e, at, yaw, mid, radius), y = y(e, at, yaw, cy, radius);
            float r = 9 * ui;
            if (e == primary) {
                FighterRadarClient.diamond(buffer, x, y, r * 1.2F, green);
                // shortcut: SBW's warnings do not say who locks, the primary threat gets the line
                if (warn != Rwr.NONE) {
                    float dx = x - mid, dy = y - cy, length = Math.max(1F, Mth.sqrt(dx * dx + dy * dy));
                    float from = radius * INNER / length, to = 1 - r / length;
                    FighterRadarClient.dashed(buffer, mid + dx * from, cy + dy * from, mid + dx * to, cy + dy * to, green);
                }
            }
            if (now - firstSeen.getOrDefault(e.key(), now) < NEW_TICKS) {
                arc(buffer, x, y, r, green);
            }
        }
        // the boxes behind TRACK and LAUNCH (LAUNCH blinks, and keeps TRACK lit)
        boolean launch = warn == Rwr.LAUNCH && now / 5 % 2 == 0;
        if (warn != Rwr.NONE) {
            box(buffer, ui, ui, 33 * ui, ui, green, hud);
        }
        if (launch) {
            box(buffer, size - 41 * ui, ui, 40 * ui, ui, green, hud);
        }
        if (!hud) {
            frame(buffer, size);
        }
        BufferUploader.drawWithShader(buffer.end());

        var font = Minecraft.getInstance().font;
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        FogRenderer.setupNoFog();
        float scale = ui;
        for (var e : list) {
            String symbol = SYMBOLS[Mth.clamp(e.kind(), 0, SYMBOLS.length - 1)];
            float x = x(e, at, yaw, mid, radius) - font.width(symbol) * scale / 2;
            float y = y(e, at, yaw, cy, radius) - (font.lineHeight - 1) * scale / 2;
            FighterRadarClient.text(buffers, symbol, x, y, scale);
        }
        if (warn != Rwr.NONE) {
            FighterRadarClient.text(buffers, "TRACK", ui + (33 * ui - font.width("TRACK") * ui) / 2, 3 * ui, ui);
        }
        if (launch) {
            FighterRadarClient.text(buffers, "LAUNCH", size - 41 * ui + (40 * ui - font.width("LAUNCH") * ui) / 2, 3 * ui, ui);
        }
        String label = armSelected() ? "ARM" : "";
        FighterRadarClient.text(buffers, label, 4 * ui, size - 12 * ui, ui);
        buffers.endBatch();
    }

    /**
     * Start-up, unlike the radar's self test list: the three rings draw themselves round, the twelve cuts click in one by
     * one, the aircraft appears, all under a turning test line.
     */
    private static void boot(BufferBuilder buffer, int size, float progress, boolean hud) {
        float ui = size / 128F, mid = size / 2F, radius = 56 * ui;
        int green = FighterRadarClient.GREEN, line = 0xC0000000 | green & 0xFFFFFF;
        face(buffer, mid, mid, radius, hud);
        float[] rings = {1F, MIDDLE, INNER};
        for (int i = 0; i < rings.length; i++) {
            float drawn = 360 * Mth.clamp((progress - i * 0.12F) / 0.3F, 0F, 1F);
            for (int deg = 0; deg < drawn; deg += 5) {
                float a = deg * Mth.DEG_TO_RAD, b = (deg + 5) * Mth.DEG_TO_RAD, r = radius * rings[i];
                FighterRadarClient.line(buffer, mid + r * Mth.sin(a), mid - r * Mth.cos(a), mid + r * Mth.sin(b), mid - r * Mth.cos(b), line);
            }
        }
        for (int i = 0; i < 12 && progress >= 0.55F + i * 0.025F; i++) {
            float s = Mth.sin(i * 30 * Mth.DEG_TO_RAD), c = Mth.cos(i * 30 * Mth.DEG_TO_RAD);
            FighterRadarClient.line(buffer, mid + (radius - 5 * ui) * s, mid - (radius - 5 * ui) * c, mid + radius * s, mid - radius * c, green);
        }
        if (progress >= 0.85F) {
            delta(buffer, mid, mid, ui, green);
        } else {
            float turn = progress * 5 * Mth.TWO_PI;
            FighterRadarClient.line(buffer, mid, mid, mid + radius * Mth.sin(turn), mid - radius * Mth.cos(turn), green);
        }
    }

    /** Own aircraft: a generic delta wing. */
    private static void delta(BufferBuilder buffer, float x, float y, float ui, int argb) {
        float k = 1.2F * ui;
        for (int i = 0; i < DELTA.length; i++) {
            float[] p = DELTA[i], q = DELTA[(i + 1) % DELTA.length];
            FighterRadarClient.line(buffer, x + p[0] * k, y + p[1] * k, x + q[0] * k, y + q[1] * k, argb);
        }
    }

    /** The radar screen's thin outline, at this picture's size. */
    static void frame(BufferBuilder buffer, int size) {
        int color = 0x80A0FFB0;
        float edge = size - 0.5F;
        FighterRadarClient.line(buffer, 0, 0.5F, size, 0.5F, color);
        FighterRadarClient.line(buffer, 0, edge, size, edge, color);
        FighterRadarClient.line(buffer, 0.5F, 1, 0.5F, size - 1, color);
        FighterRadarClient.line(buffer, edge, 1, edge, size - 1, color);
    }

    private static void box(BufferBuilder buffer, float x, float y, float width, float ui, int argb, boolean hud) {
        float height = 11 * ui;
        FighterRadarClient.quad(buffer, hud ? BACKING : 0x40000000 | argb & 0xFFFFFF, x, y, x, y + height, x + width, y + height, x + width, y);
        FighterRadarClient.line(buffer, x, y, x + width, y, argb);
        FighterRadarClient.line(buffer, x + width, y, x + width, y + height, argb);
        FighterRadarClient.line(buffer, x + width, y + height, x, y + height, argb);
        FighterRadarClient.line(buffer, x, y + height, x, y, argb);
    }

    /** The scope's face, the same at start-up and after. */
    private static void face(BufferBuilder buffer, float x, float y, float radius, boolean hud) {
        disc(buffer, x, y, radius, hud ? HUD_FACE : SCREEN_FACE);
    }

    private static void disc(BufferBuilder buffer, float x, float y, float r, int argb) {
        for (int deg = 0; deg < 360; deg += 5) {
            float a = deg * Mth.DEG_TO_RAD, b = (deg + 5) * Mth.DEG_TO_RAD;
            FighterRadarClient.quad(buffer, argb, x, y, x + r * Mth.sin(a), y - r * Mth.cos(a), x + r * Mth.sin(b), y - r * Mth.cos(b), x, y);
        }
    }

    /** The weapon this client has selected in its aircraft fires the AGM-88. */
    static boolean armSelected() {
        VehicleEntity aircraft = aircraft();
        var gun = aircraft == null ? null : aircraft.getGunData(Minecraft.getInstance().player);
        // get(), not compute(): compute() ignores the selected ammo's override (the HARM is the jets' third ammo)
        return gun != null && ARM.equals(gun.get(GunProp.PROJECTILE).getItemId());
    }

    private static double distance(Vec3 at, Rwr.Emitter e) {
        return Mth.length(e.x() - at.x, e.z() - at.z);
    }

    /** Bearing off the nose in radians, positive to the right. */
    private static float bearing(Rwr.Emitter e, Vec3 at, float yaw) {
        return Rwr.offNose(at.x, at.z, yaw, e.x(), e.z()) * Mth.DEG_TO_RAD;
    }

    private static float x(Rwr.Emitter e, Vec3 at, float yaw, float mid, float radius) {
        return mid + RINGS[Mth.clamp(e.kind(), 0, RINGS.length - 1)] * radius * Mth.sin(bearing(e, at, yaw));
    }

    private static float y(Rwr.Emitter e, Vec3 at, float yaw, float mid, float radius) {
        return mid - RINGS[Mth.clamp(e.kind(), 0, RINGS.length - 1)] * radius * Mth.cos(bearing(e, at, yaw));
    }

    private static void circle(BufferBuilder buffer, float x, float y, float r, int argb) {
        for (int deg = 0; deg < 360; deg += 5) {
            float a = deg * Mth.DEG_TO_RAD, b = (deg + 5) * Mth.DEG_TO_RAD;
            FighterRadarClient.line(buffer, x + r * Mth.sin(a), y - r * Mth.cos(a), x + r * Mth.sin(b), y - r * Mth.cos(b), argb);
        }
    }

    /** Upper half circle: Hoggit's "new threat" mark. */
    private static void arc(BufferBuilder buffer, float x, float y, float r, int argb) {
        for (int deg = -90; deg < 90; deg += 10) {
            float a = deg * Mth.DEG_TO_RAD, b = (deg + 10) * Mth.DEG_TO_RAD;
            FighterRadarClient.line(buffer, x + r * Mth.sin(a), y - r * Mth.cos(a), x + r * Mth.sin(b), y - r * Mth.cos(b), argb);
        }
    }
}
