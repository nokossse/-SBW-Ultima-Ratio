package com.nokosse.ultimaratio.client;

import com.atsuishio.superbwarfare.data.gun.GunProp;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.event.ClientEventHandler;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.nokosse.ultimaratio.UltimaRatio;
import com.nokosse.ultimaratio.entity.FighterRadar;
import com.nokosse.ultimaratio.event.MapScanner;
import com.nokosse.ultimaratio.mixin.OptionsAccessor;
import com.nokosse.ultimaratio.network.MapRequestMessage;
import com.nokosse.ultimaratio.network.MapTileMessage;
import com.nokosse.ultimaratio.network.ModNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The Gripen's centre display: a plan and relief map (pale blue water, beige ground by height, contour lines), heading up
 * with the jet in the middle, from the regions MapScanner sends. The view distance circle, tracks, bombs and their
 * impact points are drawn over it; its range is the radar's zoom (F + wheel).
 */
public final class TopoMapClient {
    private static final int SIZE = 256, TILE = 256, TILE_BLOCKS = 512;
    private static final float MID = SIZE / 2F, RADIUS = SIZE / 2F;
    private static final ResourceLocation TEXTURE = new ResourceLocation(UltimaRatio.MODID, "map_screen");
    private static final int INK = 0xFF1C2B36;
    /** A region near the jet is asked again after this, to catch what was built or explored since; a lost request too. */
    private static final long REFRESH = 20_000, RETRY = 10_000;

    private static RenderTarget picture;
    private static ClientLevel level;
    private static final Map<Long, ResourceLocation> tiles = new HashMap<>();
    private static final Map<Long, Long> received = new HashMap<>(), asked = new HashMap<>();

    private TopoMapClient() {
    }

    public static ResourceLocation texture() {
        return picture == null ? null : TEXTURE;
    }

    private static long key(int rx, int rz) {
        return (long) rx << 32 | rz & 0xFFFFFFFFL;
    }

    /** shortcut: every region seen stays in memory (256 KB each) until the world is left. */
    private static void checkLevel() {
        if (Minecraft.getInstance().level != level) {
            level = Minecraft.getInstance().level;
            tiles.values().forEach(Minecraft.getInstance().getTextureManager()::release);
            tiles.clear();
            received.clear();
            asked.clear();
        }
    }

    public static void accept(MapTileMessage message) {
        checkLevel();
        if (message.heights().length != TILE * TILE || message.classes().length != TILE * TILE) {
            return;
        }
        long key = key(message.rx(), message.rz());
        DynamicTexture texture = new DynamicTexture(TILE, TILE, false);
        for (int z = 0; z < TILE; z++) {
            for (int x = 0; x < TILE; x++) {
                texture.getPixels().setPixelRGBA(x, z, abgr(colour(message.heights(), message.classes(), x, z)));
            }
        }
        texture.upload();
        texture.setFilter(true, false);
        ResourceLocation name = new ResourceLocation(UltimaRatio.MODID, "topo/" + message.rx() + "_" + message.rz());
        Minecraft.getInstance().getTextureManager().register(name, texture);
        tiles.put(key, name);
        received.put(key, System.currentTimeMillis());
        asked.remove(key);
    }

    private static int height(byte[] heights, int x, int z) {
        return (heights[Mth.clamp(z, 0, TILE - 1) * TILE + Mth.clamp(x, 0, TILE - 1)] & 255) * 2 - 64;
    }

    /** Land colour by height above the sea (y 63). */
    private static final int[][] RAMP = {{0, 0xF7F3E8}, {16, 0xEFE5CC}, {45, 0xE0CBA0}, {90, 0xC9AC7C}, {150, 0xAD9274},
            {220, 0xF4F2EF}};

    private static int colour(byte[] heights, byte[] classes, int x, int z) {
        byte kind = classes[z * TILE + x];
        if (kind == MapScanner.NONE) {
            return 0xD6D2C9;
        }
        if (kind == MapScanner.WATER) {
            return 0x74D3E6;
        }
        int h = height(heights, x, z), above = h - 63;
        int colour = RAMP[0][1];
        for (int i = 1; i < RAMP.length && above > RAMP[i - 1][0]; i++) {
            colour = mix(RAMP[i - 1][1], RAMP[i][1], Math.min(1F, (float) (above - RAMP[i - 1][0]) / (RAMP[i][0] - RAMP[i - 1][0])));
        }
        if (kind == MapScanner.FOREST) {
            colour = mix(colour, 0xAFE0BC, 0.6F);
        } else if (kind == MapScanner.BUILT) {
            return 0xB9BCC2;
        }
        // coast line
        if (water(classes, x - 1, z) || water(classes, x + 1, z) || water(classes, x, z - 1) || water(classes, x, z + 1)) {
            return 0x3E9DBA;
        }
        // lit from the north west
        float light = Mth.clamp((h - height(heights, x - 1, z - 1)) * 0.035F, -0.22F, 0.16F);
        colour = light > 0 ? mix(colour, 0xFFFFFF, light) : mix(colour, 0x3A3020, -light);
        int step = Math.floorDiv(h, 8), east = Math.floorDiv(height(heights, x + 1, z), 8),
                south = Math.floorDiv(height(heights, x, z + 1), 8);
        if (step != east || step != south) {
            // every fourth line stronger
            boolean major = Math.floorMod(Math.max(step, Math.max(east, south)), 4) == 0;
            colour = mix(colour, 0x8A6A40, major ? 0.55F : 0.28F);
        }
        return colour;
    }

    private static boolean water(byte[] classes, int x, int z) {
        return x >= 0 && z >= 0 && x < TILE && z < TILE && classes[z * TILE + x] == MapScanner.WATER;
    }

    private static int mix(int a, int b, float t) {
        int r = (int) Mth.lerp(t, a >> 16 & 255, b >> 16 & 255), g = (int) Mth.lerp(t, a >> 8 & 255, b >> 8 & 255),
                bl = (int) Mth.lerp(t, a & 255, b & 255);
        return r << 16 | g << 8 | bl;
    }

    /** NativeImage is ABGR. */
    private static int abgr(int rgb) {
        return 0xFF000000 | (rgb & 255) << 16 | rgb & 0xFF00 | rgb >> 16 & 255;
    }

    /** Radar off: the frame and "MAP OFF" on the dark screen; warming up ({@code boot} 0 to 1): its start-up. */
    static void off(float boot) {
        if (picture == null) {
            picture = FighterRadarClient.picture(TEXTURE, SIZE);
        }
        FighterRadarClient.begin(picture, false);
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        if (boot >= 0) {
            float left = 32, right = SIZE - 32, top = MID - 4, bottom = MID + 4, at = Mth.lerp(boot, left, right);
            int green = FighterRadarClient.GREEN;
            FighterRadarClient.quad(buffer, 0x40000000 | green & 0xFFFFFF, left, top, left, bottom, right, bottom, right, top);
            FighterRadarClient.quad(buffer, green, left, top, left, bottom, at, bottom, at, top);
        }
        FighterRadarClient.frame(buffer);
        BufferUploader.drawWithShader(buffer.end());
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        FogRenderer.setupNoFog();
        String step = boot < 0 ? "MAP OFF" : boot < 0.6F ? "MAP BIT" : boot < 0.9F ? "TERRAIN" : "MAP READY";
        FighterRadarClient.text(buffers, step, 12, 12, 2.4F);
        buffers.endBatch();
    }

    /** Draws the display; {@code range} blocks from the jet to the picture's edge, {@code heading} SBW yaw of its nose. */
    static void draw(Vec3 at, float heading, double range, List<FighterRadar.Contact> contacts, int lock, int selected) {
        checkLevel();
        if (picture == null) {
            picture = FighterRadarClient.picture(TEXTURE, SIZE);
        }
        FighterRadarClient.begin(picture, false);
        RenderSystem.clearColor(0xD6 / 255F, 0xD2 / 255F, 0xC9 / 255F, 1F);
        RenderSystem.clear(org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);

        float yaw = (heading - 180F) * Mth.DEG_TO_RAD, blocksPerPixel = (float) range / RADIUS;
        var view = new FighterRadarClient.View(at.x, at.z, Mth.sin(yaw), Mth.cos(yaw), MID, MID, blocksPerPixel);
        regions(view, at, range);

        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        // dashed circle: how far the server shows the world around the jet
        float seen = ((OptionsAccessor) Minecraft.getInstance().options).ultimaratio$serverRenderDistance() * 16 / blocksPerPixel;
        for (int deg = 0; deg < 360; deg += 8) {
            float from = deg * Mth.DEG_TO_RAD, to = (deg + 4) * Mth.DEG_TO_RAD;
            FighterRadarClient.line(buffer, MID + seen * Mth.sin(from), MID - seen * Mth.cos(from),
                    MID + seen * Mth.sin(to), MID - seen * Mth.cos(to), INK);
        }
        List<float[]> pills = bombs(buffer, view, at, contacts);
        // own jet, nose up
        FighterRadarClient.quad(buffer, 0xFFFFFFFF, MID, MID - 11, MID - 9, MID + 9, MID, MID + 4, MID + 9, MID + 9);
        FighterRadarClient.quad(buffer, INK, MID, MID - 8, MID - 6, MID + 6, MID, MID + 3, MID + 6, MID + 6);
        BufferUploader.drawWithShader(buffer.end());

        var locked = ClientEventHandler.lockingEntityVehicle != null
                ? ClientEventHandler.lockingEntityVehicle
                : ClientEventHandler.seekingEntityVehicle;
        for (var c : contacts) {
            if (c.kind() >= 0 && c.kind() <= FighterRadar.FRIENDLY) {
                boolean held = locked != null && locked.getId() == c.id() || c.id() == lock || c.id() == selected;
                FighterRadarClient.textured(FighterRadarClient.dot(c.kind() + (held ? 3 : 0)),
                        view.screenX(c.x(), c.z()) - 11, view.screenY(c.x(), c.z()) - 11, 22, 22);
            }
        }
        // north, on the rim; own position; width of the picture's half
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        FogRenderer.setupNoFog();
        Font font = Minecraft.getInstance().font;
        float north = -heading * Mth.DEG_TO_RAD;
        text(buffers, font, "N", MID + 112 * Mth.sin(north) - font.width("N"), MID - 112 * Mth.cos(north) - 8);
        String scale = range >= 1000 ? String.format(java.util.Locale.ROOT, "%.1f km", range / 1000) : Math.round(range) + " m";
        text(buffers, font, scale, SIZE - 6 - font.width(scale) * 2, SIZE - 22);
        text(buffers, font, "X " + Mth.floor(at.x), 6, SIZE - 42);
        text(buffers, font, "Z " + Mth.floor(at.z), 6, SIZE - 22);
        for (float[] pill : pills) {
            String distance = Math.round(pill[2]) + " m";
            text(buffers, font, distance, pill[0] - font.width(distance), pill[1] - 7);
        }
        buffers.endBatch();
    }

    private static final int BOMB = 0xFFE5484D, HALO = 0xE6FFFFFF;

    /**
     * Where bombs will land: the predicted point of the selected bomb (SBW's, as on the HUD) with its distance on a
     * white tag, and each falling bomb joined to its own impact point. Returns the tags to write: x, y, blocks.
     */
    private static List<float[]> bombs(BufferBuilder buffer, FighterRadarClient.View view, Vec3 at,
                                       List<FighterRadar.Contact> contacts) {
        float bombX = 0, bombY = 0;
        for (var c : contacts) {
            float x = view.screenX(c.x(), c.z()), y = view.screenY(c.x(), c.z());
            switch (c.kind()) {
                case FighterRadar.MISSILE -> FighterRadarClient.diamond(buffer, x, y, 6, 0xFF1565C0);
                case FighterRadar.BOMB -> {
                    bombX = x;
                    bombY = y;
                    ring(buffer, x, y, 0, 4.5F, HALO);
                    ring(buffer, x, y, 0, 3, INK);
                }
                case FighterRadar.IMPACT -> {
                    FighterRadarClient.dashed(buffer, bombX, bombY, x, y, BOMB);
                    reticle(buffer, x, y, 6);
                }
                default -> {
                }
            }
        }
        var player = Minecraft.getInstance().player;
        if (!(player.getVehicle() instanceof VehicleEntity jet)) {
            return List.of();
        }
        var gun = jet.getGunData(player);
        if (gun == null || !"@AirBomb".equals(gun.get(GunProp.CROSSHAIR))) {
            return List.of();
        }
        Vec3 hit = ClientEventHandler.bombHitPosO.lerp(ClientEventHandler.bombHitPos, Minecraft.getInstance().getFrameTime());
        float dx = view.screenX(hit.x, hit.z) - MID, dy = view.screenY(hit.x, hit.z) - MID, length = Mth.sqrt(dx * dx + dy * dy);
        // a point off the picture stays on its rim, in its direction
        float k = Math.min(1F, 108F / Math.max(length, 1F)), x = MID + dx * k, y = MID + dy * k;
        segment(buffer, MID, MID, x, y, 3.5F, HALO);
        segment(buffer, MID, MID, x, y, 1.5F, BOMB);
        reticle(buffer, x, y, 10);
        // the tag sits beside the reticle, on whichever side has room
        float distance = (float) Math.hypot(hit.x - at.x, hit.z - at.z);
        float half = Minecraft.getInstance().font.width(Math.round(distance) + " m") + 4;
        float tagX = x + 16 + 2 * half < SIZE ? x + 16 + half : x - 16 - half;
        FighterRadarClient.quad(buffer, HALO, tagX - half, y - 10, tagX - half, y + 10, tagX + half, y + 10, tagX + half, y - 10);
        return List.of(new float[]{tagX, y, distance});
    }

    /** A target ring with four ticks and a centre dot, white edged so it reads on water, land and relief. */
    private static void reticle(BufferBuilder buffer, float x, float y, float r) {
        ring(buffer, x, y, r - 2.5F, r + 1.5F, HALO);
        ring(buffer, x, y, r - 1.5F, r + 0.5F, BOMB);
        for (int i = 0; i < 4; i++) {
            float sin = i == 1 ? 1 : i == 3 ? -1 : 0, cos = i == 0 ? 1 : i == 2 ? -1 : 0;
            segment(buffer, x + sin * r, y - cos * r, x + sin * (r + 4), y - cos * (r + 4), 2, BOMB);
        }
        ring(buffer, x, y, 0, 3, HALO);
        ring(buffer, x, y, 0, 1.8F, BOMB);
    }

    private static void ring(BufferBuilder buffer, float x, float y, float inner, float outer, int argb) {
        for (int deg = 0; deg < 360; deg += 15) {
            float a = deg * Mth.DEG_TO_RAD, b = (deg + 15) * Mth.DEG_TO_RAD;
            FighterRadarClient.quad(buffer, argb, x + inner * Mth.sin(a), y - inner * Mth.cos(a), x + outer * Mth.sin(a),
                    y - outer * Mth.cos(a), x + outer * Mth.sin(b), y - outer * Mth.cos(b), x + inner * Mth.sin(b),
                    y - inner * Mth.cos(b));
        }
    }

    private static void segment(BufferBuilder buffer, float x0, float y0, float x1, float y1, float width, int argb) {
        float length = Math.max(0.001F, Mth.sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0)));
        float nx = (y0 - y1) / length * width / 2, ny = (x1 - x0) / length * width / 2;
        FighterRadarClient.quad(buffer, argb, x0 + nx, y0 + ny, x0 - nx, y0 - ny, x1 - nx, y1 - ny, x1 + nx, y1 + ny);
    }

    private static void text(net.minecraft.client.renderer.MultiBufferSource buffers, Font font, String text, float x, float y) {
        Matrix4f pose = new Matrix4f().translation(x, y, 0).scale(2, 2, 1);
        font.drawInBatch(text, 0, 0, INK, false, pose, buffers, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
    }

    /** Draws the regions under the picture and asks the server for the missing or old ones, nearest first. */
    private static void regions(FighterRadarClient.View view, Vec3 at, double range) {
        // farthest point of the picture from its centre: a corner
        double reach = range * 1.42;
        int cx = Mth.floor(at.x) >> 9, cz = Mth.floor(at.z) >> 9, r = Mth.ceil(reach / TILE_BLOCKS);
        long now = System.currentTimeMillis();
        asked.values().removeIf(time -> now - time > RETRY);
        for (int ring = 0; ring <= r; ring++) {
            for (int rx = cx - ring; rx <= cx + ring; rx++) {
                for (int rz = cz - ring; rz <= cz + ring; rz++) {
                    if (Math.max(Math.abs(rx - cx), Math.abs(rz - cz)) != ring) {
                        continue;
                    }
                    long key = key(rx, rz);
                    Long got = received.get(key);
                    if ((got == null || ring <= 1 && now - got > REFRESH) && asked.size() < 4 && !asked.containsKey(key)) {
                        asked.put(key, now);
                        ModNetwork.CHANNEL.sendToServer(new MapRequestMessage(rx, rz));
                    }
                    ResourceLocation tile = tiles.get(key);
                    if (tile != null) {
                        double x0 = (double) rx * TILE_BLOCKS, z0 = (double) rz * TILE_BLOCKS, x1 = x0 + TILE_BLOCKS, z1 = z0 + TILE_BLOCKS;
                        FighterRadarClient.textured(tile, view.screenX(x0, z0), view.screenY(x0, z0), view.screenX(x0, z1),
                                view.screenY(x0, z1), view.screenX(x1, z1), view.screenY(x1, z1), view.screenX(x1, z0),
                                view.screenY(x1, z0));
                    }
                }
            }
        }
    }
}
