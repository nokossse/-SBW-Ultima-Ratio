package com.nokosse.ultimaratio.client;

import com.atsuishio.superbwarfare.client.ClientSyncedEntityHandler;
import com.atsuishio.superbwarfare.data.gun.GunProp;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.event.ClientEventHandler;
import com.atsuishio.superbwarfare.tools.SeekTool;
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
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The Gripen's centre display: a plan and relief map (pale blue water, beige ground by height, contour lines), heading up
 * with the jet in the middle. Loaded chunks are drawn by the client at once, the rest comes from the regions MapScanner
 * sends. The view distance circle, tracks, bombs and their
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
    /** One region's samples and their picture. */
    private static final class Tile {
        final byte[] heights = new byte[TILE * TILE], classes = new byte[TILE * TILE];
        final DynamicTexture texture = new DynamicTexture(TILE, TILE, false);
        final ResourceLocation name;
        boolean dirty = true;

        Tile(int rx, int rz) {
            this.name = new ResourceLocation(UltimaRatio.MODID, "topo/" + rx + "_" + rz);
            paint(this, 0, 0, TILE, TILE);
            Minecraft.getInstance().getTextureManager().register(this.name, this.texture);
        }
    }

    private static final Map<Long, Tile> tiles = new HashMap<>();
    private static final Map<Long, Long> received = new HashMap<>(), asked = new HashMap<>();
    /** When each loaded chunk was last drawn; again after REDRAW, for what has been built or destroyed since. */
    private static final Map<Long, Long> drawn = new HashMap<>();
    private static final long REDRAW = 3_000;
    private static final int CHUNKS_PER_FRAME = 40;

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
            tiles.values().forEach(tile -> Minecraft.getInstance().getTextureManager().release(tile.name));
            drawn.clear();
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
        Tile tile = tiles.computeIfAbsent(key, k -> new Tile(message.rx(), message.rz()));
        for (int i = 0; i < TILE * TILE; i++) {
            // what the server has not saved yet keeps what the client drew itself
            if (message.classes()[i] != MapScanner.NONE) {
                tile.classes[i] = message.classes()[i];
                tile.heights[i] = message.heights()[i];
            }
        }
        paint(tile, 0, 0, TILE, TILE);
        received.put(key, System.currentTimeMillis());
        asked.remove(key);
    }

    /** Colours the samples from (x0, z0) to (x1, z1), kept inside the tile. */
    private static void paint(Tile tile, int x0, int z0, int x1, int z1) {
        for (int z = Math.max(0, z0); z < Math.min(TILE, z1); z++) {
            for (int x = Math.max(0, x0); x < Math.min(TILE, x1); x++) {
                tile.texture.getPixels().setPixelRGBA(x, z, abgr(colour(tile.heights, tile.classes, x, z)));
            }
        }
        tile.dirty = true;
    }

    /** Draws the loaded chunks around the jet, nearest first, a few each frame: the ground shows as soon as it is there. */
    private static void loadedChunks(Vec3 at) {
        int cx = Mth.floor(at.x) >> 4, cz = Mth.floor(at.z) >> 4, r = Minecraft.getInstance().options.getEffectiveRenderDistance();
        int budget = CHUNKS_PER_FRAME, minY = level.getMinBuildHeight();
        long now = System.currentTimeMillis();
        for (int ring = 0; ring <= r && budget > 0; ring++) {
            for (int x = cx - ring; x <= cx + ring && budget > 0; x++) {
                // the ring's edges only
                int step = Math.abs(x - cx) == ring ? 1 : Math.max(1, 2 * ring);
                for (int z = cz - ring; z <= cz + ring && budget > 0; z += step) {
                    long chunkKey = key(x, z);
                    Long last = drawn.get(chunkKey);
                    if (last != null && now - last < REDRAW || !level.hasChunk(x, z)) {
                        continue;
                    }
                    var chunk = level.getChunk(x, z);
                    if (chunk.isEmpty()) {
                        continue;
                    }
                    drawn.put(chunkKey, now);
                    budget--;
                    int rx = x >> 5, rz = z >> 5, px = (x & 31) * 8, pz = (z & 31) * 8;
                    Tile tile = tiles.computeIfAbsent(key(rx, rz), k -> new Tile(rx, rz));
                    BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
                    MapScanner.sample(tile.classes, tile.heights, x & 31, z & 31, minY,
                            (bx, bz) -> {
                                // the client has no heightmap without leaves: go down through them
                                int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
                                pos.set(chunk.getPos().getBlockX(bx), y, chunk.getPos().getBlockZ(bz));
                                while (y > minY) {
                                    var state = chunk.getBlockState(pos.setY(y));
                                    if (!state.isAir() && !state.is(BlockTags.LEAVES)) {
                                        break;
                                    }
                                    y--;
                                }
                                return y;
                            },
                            (bx, bz) -> chunk.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz),
                            (bx, by, bz) -> chunk.getBlockState(pos.set(chunk.getPos().getBlockX(bx), by, chunk.getPos().getBlockZ(bz))));
                    // one sample further: coast, shading and contours look at their neighbours
                    paint(tile, px - 1, pz - 1, px + 9, pz + 9);
                }
            }
        }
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
        float light = Mth.clamp((h - known(heights, classes, x - 1, z - 1, h)) * 0.035F, -0.22F, 0.16F);
        colour = light > 0 ? mix(colour, 0xFFFFFF, light) : mix(colour, 0x3A3020, -light);
        int step = Math.floorDiv(h, 8), east = Math.floorDiv(known(heights, classes, x + 1, z, h), 8),
                south = Math.floorDiv(known(heights, classes, x, z + 1, h), 8);
        if (step != east || step != south) {
            // every fourth line stronger
            boolean major = Math.floorMod(Math.max(step, Math.max(east, south)), 4) == 0;
            colour = mix(colour, 0x8A6A40, major ? 0.55F : 0.28F);
        }
        return colour;
    }

    /** The neighbour's height, or {@code own} where nothing is known there. */
    private static int known(byte[] heights, byte[] classes, int x, int z, int own) {
        int index = Mth.clamp(z, 0, TILE - 1) * TILE + Mth.clamp(x, 0, TILE - 1);
        return classes[index] == MapScanner.NONE ? own : height(heights, x, z);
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

    /** Switched off. */
    static void darken() {
        if (picture == null) {
            picture = FighterRadarClient.picture(TEXTURE, SIZE);
        }
        FighterRadarClient.begin(picture, false);
        FighterRadarClient.dark();
    }

    /** Radar off outside the cockpit's dark screen: the frame and "MAP OFF"; warming up ({@code boot} 0 to 1): its start-up. */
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
        loadedChunks(at);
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

        vehicles(view, heading, lock, selected);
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

    /**
     * The vehicles the team's tactical map (SBW) shows, friendly and hostile, with its icons: what the team does not see
     * there is not on this map either. The pilot's own target is ringed; off the picture, faded on its edge.
     */
    private static void vehicles(FighterRadarClient.View view, float heading, int lock, int selected) {
        var player = Minecraft.getInstance().player;
        var friendly = new HashMap<Integer, Entity>();
        ClientSyncedEntityHandler.getSyncedFriendlyEntities(level).forEach(e -> friendly.put(e.getId(), e));
        // the real entity, when loaded, over the synced stand-in
        new SeekTool.Builder(player).friendly().notPlayer().build().forEach(e -> friendly.put(e.getId(), e));
        var hostile = new HashMap<Integer, Entity>();
        ClientSyncedEntityHandler.getSyncedHostileEntities(level).forEach(e -> hostile.put(e.getId(), e));
        var locked = ClientEventHandler.lockingEntityVehicle != null
                ? ClientEventHandler.lockingEntityVehicle
                : ClientEventHandler.seekingEntityVehicle;
        for (var side : List.of(friendly, hostile)) {
            float[] colour = side == friendly ? new float[]{0.08F, 0.52F, 0.28F} : new float[]{0.83F, 0.16F, 0.16F};
            for (Entity e : side.values()) {
                if (!(e instanceof VehicleEntity vehicle) || e.getVehicle() != null || e == player.getVehicle()) {
                    continue;
                }
                float x = view.screenX(e.getX(), e.getZ()), y = view.screenY(e.getX(), e.getZ());
                float cx = Mth.clamp(x, 12, SIZE - 12), cy = Mth.clamp(y, 12, SIZE - 12);
                float alpha = x == cx && y == cy ? 1F : 0.5F;
                ResourceLocation icon = icon(vehicle);
                float turn = (e.getYRot() - heading) * Mth.DEG_TO_RAD;
                // a white edge keeps it readable on any ground
                RenderSystem.setShaderColor(1F, 1F, 1F, alpha);
                turned(icon, cx, cy, 13, turn);
                RenderSystem.setShaderColor(colour[0], colour[1], colour[2], alpha);
                turned(icon, cx, cy, 10, turn);
                RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
                boolean held = locked != null && locked.getId() == e.getId() || e.getId() == lock || e.getId() == selected;
                if (held) {
                    ring(cx, cy, 16);
                }
            }
        }
    }

    private static void turned(ResourceLocation texture, float x, float y, float half, float turn) {
        float cos = Mth.cos(turn) * half, sin = Mth.sin(turn) * half;
        FighterRadarClient.textured(texture, x - cos + sin, y - sin - cos, x - cos - sin, y - sin + cos,
                x + cos - sin, y + sin + cos, x + cos + sin, y + sin - cos);
    }

    private static void ring(float x, float y, float radius) {
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int deg = 0; deg < 360; deg += 20) {
            float from = deg * Mth.DEG_TO_RAD, to = (deg + 20) * Mth.DEG_TO_RAD;
            FighterRadarClient.line(buffer, x + radius * Mth.sin(from), y - radius * Mth.cos(from),
                    x + radius * Mth.sin(to), y - radius * Mth.cos(to), INK);
        }
        BufferUploader.drawWithShader(buffer.end());
    }

    /** SBW's tactical map icon for this vehicle. */
    private static ResourceLocation icon(VehicleEntity vehicle) {
        String name = switch (vehicle.getVehicleType()) {
            case AIRPLANE -> "aircraft";
            case HELICOPTER -> "helicopter";
            case TANK -> "tank";
            case APC -> "apc";
            case AA -> "aa";
            case CAR -> "car";
            case ARTILLERY -> "artillery";
            case DRONE -> "drone";
            case BOAT -> "boat";
            case DEFENSE -> "defense";
            case AIRSHIP -> "airship";
            default -> "indicator";
        };
        return new ResourceLocation("superbwarfare", "textures/overlay/tactical_map/vehicle/" + name + ".png");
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
                    Tile tile = tiles.get(key);
                    if (tile != null) {
                        if (tile.dirty) {
                            tile.texture.upload();
                            tile.texture.setFilter(true, false);
                            tile.dirty = false;
                        }
                        double x0 = (double) rx * TILE_BLOCKS, z0 = (double) rz * TILE_BLOCKS, x1 = x0 + TILE_BLOCKS, z1 = z0 + TILE_BLOCKS;
                        FighterRadarClient.textured(tile.name, view.screenX(x0, z0), view.screenY(x0, z0), view.screenX(x0, z1),
                                view.screenY(x0, z1), view.screenX(x1, z1), view.screenY(x1, z1), view.screenX(x1, z0),
                                view.screenY(x1, z0));
                    }
                }
            }
        }
    }
}
