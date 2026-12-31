package com.nokosse.ultimaratio.client;

import com.atsuishio.superbwarfare.client.ClientSyncedEntityHandler;
import com.atsuishio.superbwarfare.client.map.TacticalMapCache;
import com.atsuishio.superbwarfare.client.screens.FuMO25Screen;
import com.atsuishio.superbwarfare.tools.VectorToolKt;
import com.nokosse.ultimaratio.UltimaRatioConfig;
import com.nokosse.ultimaratio.block.Gf300Block;
import com.nokosse.ultimaratio.block.entity.Gf300BlockEntity;
import com.nokosse.ultimaratio.entity.MambaEntity;
import com.nokosse.ultimaratio.network.RadarBlockToggleMessage;
import com.nokosse.ultimaratio.network.RadarLockMessage;
import com.nokosse.ultimaratio.entity.RadarTracks;
import java.util.function.IntSupplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import java.util.Locale;
import java.util.function.Supplier;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.event.ClientEventHandler;
import com.atsuishio.superbwarfare.data.gun.GunProp;
import com.atsuishio.superbwarfare.init.ModKeyMappings;
import com.atsuishio.superbwarfare.inventory.menu.AbstractVehicleContainerMenu;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.nokosse.ultimaratio.UltimaRatio;
import com.nokosse.ultimaratio.entity.FighterRadar;
import com.nokosse.ultimaratio.entity.Go12Entity;
import com.nokosse.ultimaratio.entity.RadarCarrier;
import com.nokosse.ultimaratio.entity.RadarVehicleEntity;
import com.nokosse.ultimaratio.entity.RafaleEntity;
import com.nokosse.ultimaratio.mixin.OptionsAccessor;
import com.nokosse.ultimaratio.network.FighterRadarToggleMessage;
import com.nokosse.ultimaratio.network.ModNetwork;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.lwjgl.glfw.GLFW;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Radar scopes, client side. Fighter: a black sector (own jet at its apex, air contacts only) in the RWR's style, drawn on
 * the Rafale's radar_display and on the HUD (see onRenderGui), with a green box on screen over each track. Radar trucks (ARABEL, NG, VCMR) and radar blocks
 * (GF300, GM400, Giraffe 1X): a picture over SBW's tactical map, heading up (blocks: north up) with the radar in the middle, on the HUD or in the block's
 * screen, and an on/off button. MAMBA and VL MICA: an auto fire button.
 */
@Mod.EventBusSubscriber(modid = UltimaRatio.MODID, value = Dist.CLIENT)
public final class FighterRadarClient {
    private static final int SIZE = 256;
    /** The RWR's and the fighter radar's pictures are coarser: one image pixel a dot, like War Thunder's. */
    private static final int RWR_SIZE = 128;
    /** The single cockpit display is showing the RWR: texture() hands out the RWR's picture. */
    private static boolean screenShowsRwr;
    /** Symbol sizes are given for a 128 px screen and scaled by this. */
    static final float UI = SIZE / 128F;
    private static final int LINE = SIZE / 256;
    /** Fighter sector, in RWR_SIZE pixels: its apex, and its radius (set by drawSector so the whole cone fits). */
    private static float apexX;
    /** On the HUD the sector stands as tall as the RWR's circle (112 px); at 60 degrees a side that needs a wider picture. */
    private static final int HUD_SECTOR_WIDTH = 208;
    private static float apexY, sectorRadius;
    /** Ground radars: picture centre and radius. */
    private static final float MID = SIZE / 2F, GROUND_RADIUS = SIZE / 2F - 2 * UI;
    /** The ground radars' 150 degree sector (MobileRadar, Gf300BlockEntity), half of it. */
    private static final float SECTOR = 75F;
    private static final int DOT = Math.round(11 * UI);
    static final int GREEN = 0xFF46FF66;
    private static final ResourceLocation TEXTURE = new ResourceLocation(UltimaRatio.MODID, "fighter_radar");
    /** By FighterRadar kind, then the "_select" versions for the target being locked. */
    private static final String[] DOTS = {"red", "yellow", "green"};

    private static List<FighterRadar.Contact> contacts = List.of();
    /** The picture is drawn by the GPU into this, at most 30 times a second. */
    private static RenderTarget target, rwrPicture, jetPicture;
    private static final ResourceLocation JET_TEXTURE = new ResourceLocation(UltimaRatio.MODID, "jet_radar");
    /** In an aircraft: texture() hands out the fighter sector's picture. */
    private static boolean jetShown;
    private static final ResourceLocation RWR_TEXTURE = new ResourceLocation(UltimaRatio.MODID, "rwr_screen");
    private static final ResourceLocation[] OVERLAYS = new ResourceLocation[2];
    private static ResourceLocation[] dots;
    private static long drawnAt;

    private static Button toggle;
    private static Supplier<Component> toggleLabel;
    /** Controller cell of the radar block whose (FuMO-25) screen is open, else null. */
    private static BlockPos blockRadar;
    /** Share of a radar block's range its picture shows (mouse wheel in its screen), 1 = all of it. */
    private static float blockZoom = 1F;
    /** Where the radar block's picture sits in the FuMO-25 screen, and its size. */
    private static final int BLOCK_PICTURE_X = 8, BLOCK_PICTURE_Y = 11, BLOCK_PICTURE = 147;
    /** The last picture drawn, to find what a click on it points at. */
    private static View lastView;
    /** The track clicked on a ground radar's picture (entity id), -1: none. */
    private static int selected = -1;
    /** The lock button beside a ground radar's picture, and the lock of its radar. */
    private static Button lockButton;
    private static IntSupplier lockOf;

    /**
     * Registered in ModEntityRenderers (mod bus). F, free in SBW (vanilla's swap hands is held back in a radar jet):
     * a tap switches the fighter radar, held with the wheel it zooms the picture instead of switching weapons.
     */
    public static final KeyMapping RADAR_KEY = new KeyMapping("key.ultimaratio.fighter_radar",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F, "key.categories.ultimaratio");
    /** F is down; the wheel turned or the long press fired while it was (then its release does not switch the radar). */
    private static boolean radarHeld, scrolled;
    /** Ticks F has been held; at HOLD_TICKS it switches the radar. */
    private static int heldTicks;
    private static final int HOLD_TICKS = 15;
    /** Share of the fighter's or radar truck's range its picture shows, 1 = all of it. */
    private static float vehicleZoom = 1F;
    /** Game time the piloted jet's radar was seen warming up from, else -1. */
    private static long warmStart = -1;
    /** Chunks handed to SBW's map cache for this level (SBW feeds it only when its server option enable_tactical_map is on). */
    private static final java.util.Set<Long> fedChunks = new java.util.HashSet<>();
    private static net.minecraft.client.multiplayer.ClientLevel fedLevel;

    private FighterRadarClient() {
    }

    /** Enemy aircraft on the picture at the last update: one that was not chimes (a track that left and came back too). */
    private static java.util.Set<Integer> enemyAircraft = java.util.Set.of();

    /** Speed of each track in km/h, from how far it went between two updates. */
    private static final java.util.Map<Integer, Integer> speeds = new java.util.HashMap<>();

    public static void setContacts(List<FighterRadar.Contact> list) {
        for (var c : list) {
            for (var old : contacts) {
                // same kind: a bomb's impact point shares its id
                if (old.id() == c.id() && old.kind() == c.kind() && c.seen() > old.seen()) {
                    double blocks = Mth.length(c.x() - old.x(), c.y() - old.y(), c.z() - old.z());
                    speeds.put(c.id(), (int) Math.round(blocks / (c.seen() - old.seen()) * 72));
                }
            }
        }
        speeds.keySet().removeIf(id -> list.stream().noneMatch(c -> c.id() == id));
        contacts = list;
        var level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        java.util.Set<Integer> now = new java.util.HashSet<>();
        boolean missile = false;
        for (var c : list) {
            // own missiles come as MISSILE (datalink): only red and grey tracks count
            if (c.kind() != FighterRadar.HOSTILE && c.kind() != FighterRadar.NEUTRAL) {
                continue;
            }
            Entity e = level.getEntity(c.id());
            if (e == null) {
                var entry = ClientSyncedEntityHandler.getSyncedEntry(level, c.id());
                e = entry != null ? entry.getEntity() : null;
            }
            if (e instanceof com.atsuishio.superbwarfare.entity.projectile.MissileProjectile) {
                missile = true;
                continue;
            }
            if (c.kind() != FighterRadar.HOSTILE) {
                continue;
            }
            // airborne vehicles only (aircraft, not ground vehicles or troops)
            if (e instanceof VehicleEntity && !com.atsuishio.superbwarfare.tools.SeekTool.ON_GROUND_HEIGHT.test(e, 2.0)) {
                now.add(c.id());
            }
        }
        if (!enemyAircraft.containsAll(now)) {
            Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                    com.nokosse.ultimaratio.init.ModSounds.RADAR_CONTACT.get(), 1F));
        }
        enemyAircraft = now;
        missileTracked = missile;
        if (missile && (missileAlarm == null || !Minecraft.getInstance().getSoundManager().isActive(missileAlarm))) {
            missileAlarm = new MissileAlarm();
            Minecraft.getInstance().getSoundManager().play(missileAlarm);
        }
    }

    /** An enemy or neutral missile is on the picture; the alarm loops while it is (and the picture is shown). */
    private static boolean missileTracked;
    private static MissileAlarm missileAlarm;

    private static final class MissileAlarm extends net.minecraft.client.resources.sounds.AbstractTickableSoundInstance {
        MissileAlarm() {
            super(com.nokosse.ultimaratio.init.ModSounds.RADAR_MISSILE.get(), net.minecraft.sounds.SoundSource.MASTER,
                    net.minecraft.util.RandomSource.create());
            this.looping = true;
            this.delay = 0;
            this.relative = true;
            this.attenuation = Attenuation.NONE;
        }

        @Override
        public void tick() {
            // contacts empties when no radar screen is in use (onClientTick)
            if (!missileTracked || contacts.isEmpty()) {
                this.stop();
            }
        }
    }

    /** The radar-fitted jet whose pilot is this client, or null. */
    private static VehicleEntity pilotedJet() {
        var player = Minecraft.getInstance().player;
        return player != null && player.getVehicle() instanceof VehicleEntity jet && jet.getFirstPassenger() == player
                && ((RadarCarrier) jet).ultimaratio$hasRadar() ? jet : null;
    }

    /**
     * What the picture shows: its centre, the SBW yaw of its up (0 north, clockwise), range, sweep (centre and half width,
     * SBW yaw) and own heading for the arrow ({@code vehicle} false: a block, no arrow).
     */
    private record Scope(Vec3 at, float heading, double range, boolean fighter, boolean on, float beam, float beamHalf,
                         float ownHeading, boolean vehicle, float boot, int bootTicks, int lock) {}

    /** The scope this client looks at: its fighter, its radar truck, or the radar block whose screen is open. */
    private static Scope scope(float partialTick) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return null;
        }
        VehicleEntity jet = pilotedJet();
        if (jet != null) {
            float heading = jet.getViewYRot(partialTick) + 180F;
            float boot = warmStart < 0 ? -1F
                    : Mth.clamp((jet.level().getGameTime() - warmStart + partialTick) / FighterRadar.WARMUP, 0F, 1F);
            return new Scope(jet.getPosition(partialTick), heading, FighterRadar.RANGE * vehicleZoom, true, radarOn(jet),
                    heading + FighterRadar.beamOffset(jet, jet.level().getGameTime() + partialTick), FighterRadar.beamHalf(jet), heading, true,
                    boot, FighterRadar.WARMUP, -1);
        }
        RadarVehicleEntity truck = screenTruck();
        if (truck != null) {
            int cycle = truck.radarCycleTicks();
            // heading up, like the fighter: the picture turns with the truck
            float heading = truck.getViewYRot(partialTick) + 180F;
            Vec3 at = truck.getPosition(partialTick);
            return new Scope(at, heading, truck.radarRange() * vehicleZoom, false, truck.isRadarDishSpinning(),
                    lockedBeam(at, truck.lockTarget(), (truck.tickCount % cycle + partialTick) * 360F / cycle), SECTOR, heading, true,
                    truck.radarBootProgress(partialTick), truck.deployAnimTicks(), truck.lockTarget());
        }
        if (blockRadar != null && minecraft.screen instanceof FuMO25Screen
                && minecraft.player.level().getBlockEntity(blockRadar) instanceof Gf300BlockEntity radar) {
            return new Scope(Vec3.atCenterOf(blockRadar), 0F, radar.radarBlock().range.get() * (radar.isWider() ? 2 : 1) * blockZoom, false,
                    radar.getBlockState().getValue(Gf300Block.POWERED),
                    lockedBeam(radar.scanCenter(), radar.lockTarget(), (radar.getTick() + partialTick) * radar.degreesPerTick()),
                    SECTOR, 0F, false, -1F, 0, radar.lockTarget());
        }
        return null;
    }

    /** The radar truck this client rides, or whose inventory it has open (from outside). */
    private static RadarVehicleEntity screenTruck() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player.getVehicle() instanceof RadarVehicleEntity truck) {
            return truck;
        }
        return minecraft.screen instanceof AbstractContainerScreen<?> screen && screen.getMenu() instanceof AbstractVehicleContainerMenu menu
                && menu.getVehicle() instanceof RadarVehicleEntity truck ? truck : null;
    }

    /** A locked ground radar's sector points at its target (SBW yaw), else {@code turning}. */
    private static float lockedBeam(Vec3 center, int lock, float turning) {
        if (lock < 0) {
            return turning;
        }
        Entity e = Minecraft.getInstance().level.getEntity(lock);
        if (e != null) {
            return (float) RadarTracks.scanYaw(center, e.position());
        }
        for (var c : contacts) {
            if (c.id() == lock) {
                return (float) RadarTracks.scanYaw(center, new Vec3(c.x(), c.y(), c.z()));
            }
        }
        return turning;
    }

    private static boolean radarOn(VehicleEntity jet) {
        return ((RadarCarrier) jet).ultimaratio$radarOn();
    }

    /** What F works on: the radar jet this client pilots, or the radar truck it rides in any seat. */
    private static VehicleEntity radarVehicle() {
        VehicleEntity jet = pilotedJet();
        return jet != null ? jet
                : Minecraft.getInstance().player != null
                && Minecraft.getInstance().player.getVehicle() instanceof RadarVehicleEntity truck ? truck : null;
    }

    private static boolean radarWarming(VehicleEntity jet) {
        return ((RadarCarrier) jet).ultimaratio$radarWarming();
    }

    /** F: a tap (released without the wheel) shows or hides the aircraft's HUD pictures (cockpit view: steps its screen; truck: picture on/off), a 0.75 s hold switches the radar. Before vanilla reads its own swap-hands key. */
    private static void radarKey() {
        boolean clicked = false;
        while (RADAR_KEY.consumeClick()) {
            clicked = true;
        }
        VehicleEntity radar = radarVehicle();
        VehicleEntity jet = radar != null ? radar : RwrClient.aircraft();
        if (jet == null) {
            radarHeld = false;
            return;
        }
        var swap = Minecraft.getInstance().options.keySwapOffhand;
        if (swap.same(RADAR_KEY)) {
            while (swap.consumeClick()) {
                // swapping hands in the cockpit is never what F means here
            }
        }
        boolean down = RADAR_KEY.isDown();
        if ((clicked || down) && !radarHeld) {
            radarHeld = true;
            scrolled = false;
            heldTicks = 0;
        }
        // held 0.75 s without the wheel: the radar switch (only what has a radar)
        if (radarHeld && down && !scrolled && ++heldTicks == HOLD_TICKS && radar != null) {
            ModNetwork.CHANNEL.sendToServer(new FighterRadarToggleMessage(radar.getId()));
            switchClick();
            scrolled = true;
        }
        // a tap: HUD pictures on/off or, in a cockpit, the next screen (aircraft); picture on/off (truck)
        if (radarHeld && !down) {
            radarHeld = false;
            if (!scrolled && heldTicks < HOLD_TICKS) {
                if (jet instanceof RadarVehicleEntity) {
                    groundDisplay = !groundDisplay;
                } else if (onHud(jet)) {
                    hudHidden = !hudHidden;
                } else {
                    nextScreen();
                }
                switchClick();
            }
        }
    }

    /** F held in a radar jet or truck: wheel up zooms the radar picture in, down out (all of the range to an eighth of it). */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onScroll(InputEvent.MouseScrollingEvent event) {
        if ((radarHeld || RADAR_KEY.isDown()) && radarVehicle() != null) {
            vehicleZoom = Mth.clamp(vehicleZoom * (event.getScrollDelta() > 0 ? 0.8F : 1.25F), 0.125F, 1F);
            scrolled = true;
            event.setCanceled(true); // SBW's weapon switch never sees it
        }
    }

    /** Neutral tracks beyond view: SBW only hands hostile ones to its seekers (SeekToolBuilderMixin adds these). */
    public static List<Entity> neutralTargets() {
        VehicleEntity jet = pilotedJet();
        List<Entity> targets = new ArrayList<>();
        if (jet == null || !radarOn(jet)) {
            return targets;
        }
        for (var c : contacts) {
            var entry = c.kind() == FighterRadar.NEUTRAL && jet.level().getEntity(c.id()) == null
                    ? ClientSyncedEntityHandler.getSyncedEntry(jet.level(), c.id()) : null;
            if (entry != null) {
                targets.add(entry.getEntity());
            }
        }
        return targets;
    }

    public static ResourceLocation texture() {
        if (target == null) {
            target = picture(TEXTURE, SIZE);
        }
        if (screenShowsRwr && rwrPicture != null) {
            return RWR_TEXTURE;
        }
        return jetShown && jetPicture != null ? JET_TEXTURE : TEXTURE;
    }

    /** The RWR's own picture (HUD, or the Gripen's RWR display), null before it was first drawn. */
    public static ResourceLocation rwrTexture() {
        return rwrPicture == null ? null : RWR_TEXTURE;
    }

    /** The Gripen's dashboard has a display each for the radar and the RWR. */
    private static boolean twoDisplays(VehicleEntity aircraft) {
        return aircraft != null && aircraft.getType() == com.nokosse.ultimaratio.init.ModEntities.JAS39E.get();
    }

    static RenderTarget picture(ResourceLocation name, int size) {
        RenderTarget picture = new TextureTarget(size, size, false, Minecraft.ON_OSX);
        Minecraft.getInstance().getTextureManager().register(name, new AbstractTexture() {
            @Override
            public int getId() {
                return picture.getColorTextureId();
            }

            @Override
            public void releaseId() {
            }

            @Override
            public void load(ResourceManager manager) {
            }
        });
        return picture;
    }

    /** The aircraft's pictures are on the HUD, except in first person in a jet with a cockpit display. */
    private static boolean onHud(VehicleEntity aircraft) {
        return !Minecraft.getInstance().options.getCameraType().isFirstPerson() || !(aircraft instanceof RafaleEntity);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            radarKey();
            return;
        }
        if (Minecraft.getInstance().isPaused()) {
            return;
        }
        VehicleEntity jet = pilotedJet();
        if (jet != null && radarWarming(jet)) {
            if (warmStart < 0) {
                warmStart = jet.level().getGameTime();
            }
        } else {
            warmStart = -1;
        }
        Scope scope = scope(1F);
        if (scope == null) {
            contacts = List.of();
            return;
        }
        // only the ground radars' pictures have a map
        if (scope.fighter()) {
            return;
        }
        var level = Minecraft.getInstance().level;
        feedMap(level, Minecraft.getInstance().player.blockPosition());
        // SBW only feeds its map cache while the tactical map screen is open; every tick keeps each batch small
        TacticalMapCache.INSTANCE.processPendingChunks(scope.at().x, scope.at().z, 64);
        TacticalMapCache.INSTANCE.processChunkUpdates(level, scope.at().x, scope.at().z);
        if (level.getGameTime() % 10 == 0) {
            TacticalMapCache.INSTANCE.uploadDirtyTextures();
        }
    }

    /**
     * Queues each loaded chunk around the player once, so the map draws whatever SBW's enable_tactical_map says (off by
     * default: every new world). The cache is cleared when the level unloads, hence one set per level.
     */
    private static void feedMap(net.minecraft.client.multiplayer.ClientLevel level, net.minecraft.core.BlockPos at) {
        if (level != fedLevel) {
            fedLevel = level;
            fedChunks.clear();
        }
        int r = Minecraft.getInstance().options.getEffectiveRenderDistance(), cx = at.getX() >> 4, cz = at.getZ() >> 4;
        for (int x = cx - r; x <= cx + r; x++) {
            for (int z = cz - r; z <= cz + r; z++) {
                if (!level.hasChunk(x, z)) continue;
                var chunk = level.getChunk(x, z);
                if (!chunk.isEmpty() && fedChunks.add(chunk.getPos().toLong())) {
                    TacticalMapCache.INSTANCE.queueChunkUpdate(chunk);
                }
            }
        }
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        long now = System.nanoTime();
        if (now - drawnAt < 33_000_000L) {
            return;
        }
        // the screen: the radar, or (a single cockpit display; the HUD and the Gripen show both) the RWR; blank without a radar
        VehicleEntity aircraft = RwrClient.aircraft();
        boolean hud = aircraft != null && onHud(aircraft);
        boolean two = hud || twoDisplays(aircraft);
        boolean rwr = aircraft != null && !two && screen == SCREEN_RWR;
        boolean blank = aircraft != null && !rwr && pilotedJet() == null;
        Scope scope = rwr || blank ? null : scope(event.renderTickTime);
        screenShowsRwr = rwr;
        if (aircraft == null && scope == null) {
            return;
        }
        drawnAt = now;
        texture();
        boolean air = aircraft != null && !rwr;
        jetShown = air;
        if (air && jetPicture == null) {
            jetPicture = picture(JET_TEXTURE, RWR_SIZE);
        }
        if ((two || rwr) && rwrPicture == null) {
            rwrPicture = picture(RWR_TEXTURE, RWR_SIZE);
        }

        // draw into the pictures' own buffers: image coordinates, row 0 at the top of the screen picture
        RenderSystem.backupProjectionMatrix();
        PoseStack modelView = RenderSystem.getModelViewStack();
        modelView.pushPose();
        modelView.setIdentity();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.disableCull();
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        int jetWidth = hud ? HUD_SECTOR_WIDTH : RWR_SIZE;
        if (air && jetPicture.width != jetWidth) {
            jetPicture.resize(jetWidth, RWR_SIZE, Minecraft.ON_OSX);
        }
        // radar off in the cockpit: the displays are plain dark blue, no frame, no text
        boolean dark = !hud && aircraft instanceof RadarCarrier carrier && carrier.ultimaratio$hasRadar()
                && !carrier.ultimaratio$radarOn() && !carrier.ultimaratio$radarWarming();
        begin(air ? jetPicture : target, air && hud);
        if (dark) {
            dark();
        } else if (scope != null) {
            if (air) {
                drawSector(scope, hud);
            } else {
                draw(scope);
            }
        }
        if (!(air && hud)) {
            seal();
        }
        // the Gripen's centre display, cockpit view only
        if (twoDisplays(aircraft) && !hud && pilotedJet() != null) {
            Scope map = scope(event.renderTickTime);
            // goes dark and boots with the radar, like the RWR and the sector
            if (dark) {
                TopoMapClient.darken();
            } else if (map.boot() >= 0 || !map.on()) {
                TopoMapClient.off(map.boot());
            } else {
                TopoMapClient.draw(map.at(), map.heading(), map.range(), contacts, map.lock(), selected);
            }
            seal();
        }
        if (two || rwr) {
            begin(rwrPicture, hud);
            if (dark) {
                dark();
            } else {
                drawRwr(aircraft, event.renderTickTime, hud);
            }
            if (!hud) {
                seal();
            }
        }
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
        modelView.popPose();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.restoreProjectionMatrix();
        Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
    }

    /** A switched-off cockpit display: the bound picture in one colour (HSL 230, 12 %, 20 %). */
    static void dark() {
        RenderSystem.clearColor(45 / 255F, 47 / 255F, 57 / 255F, 1F);
        RenderSystem.clear(org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
    }

    /**
     * Makes the bound picture opaque again: the vanilla shaders set their own blending, so every translucent shape left
     * its own alpha behind and the cockpit screen showed the model through it.
     */
    private static void seal() {
        RenderSystem.colorMask(false, false, false, true);
        RenderSystem.clearColor(0F, 0F, 0F, 1F);
        RenderSystem.clear(org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX);
        RenderSystem.colorMask(true, true, true, true);
    }

    /** Clears and binds a picture. {@code clear}: no background (only the RWR's circle and boxes are backed, see RwrClient). */
    static void begin(RenderTarget picture, boolean clear) {
        picture.setClearColor(0.04F, 0.086F, 0.047F, clear ? 0F : 1F);
        picture.clear(Minecraft.ON_OSX);
        picture.bindWrite(true);
        // text drawn into the picture before this one leaves blending off: a screen's greys would come out white
        if (!clear) {
            RenderSystem.enableBlend();
        }
        RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, picture.width, 0, picture.height, -1, 1), VertexSorting.ORTHOGRAPHIC_Z);
        // keep an opaque buffer opaque whatever is blended into it; a clear one takes the alpha of what is drawn
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                clear ? GlStateManager.SourceFactor.ONE : GlStateManager.SourceFactor.ZERO,
                clear ? GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA : GlStateManager.DestFactor.ONE);
    }

    private static void drawRwr(VehicleEntity aircraft, float partialTick, boolean hud) {
        // the RWR boots with the radar
        float boot = warmStart < 0 ? -1F
                : Mth.clamp((aircraft.level().getGameTime() - warmStart + partialTick) / FighterRadar.WARMUP, 0F, 1F);
        RwrClient.draw(RWR_SIZE, aircraft.getPosition(partialTick), aircraft.getViewYRot(partialTick), aircraft.level().getGameTime(), hud, boot);
    }

    /**
     * World position of the scope's centre and the Minecraft yaw of its up, where the centre sits on the picture and its
     * scale, to turn world points into picture points.
     */
    record View(double x, double z, float sin, float cos, float ox, float oy, float blocksPerPixel) {
        float screenX(double wx, double wz) {
            return ox + (float) (-cos * (wx - x) - sin * (wz - z)) / blocksPerPixel;
        }

        float screenY(double wx, double wz) {
            return oy - (float) (-sin * (wx - x) + cos * (wz - z)) / blocksPerPixel;
        }
    }

    /** The ground radars' picture. */
    private static void draw(Scope scope) {
        if (scope.boot() >= 0) {
            boot(scope.boot(), scope.bootTicks());
            return;
        }
        if (!scope.on()) {
            off();
            return;
        }
        float yaw = (scope.heading() - 180F) * Mth.DEG_TO_RAD;
        Vec3 at = scope.at();
        float ox = MID, oy = MID, radius = GROUND_RADIUS;
        float blocksPerPixel = (float) scope.range() / radius;
        View view = new View(at.x, at.z, Mth.sin(yaw), Mth.cos(yaw), ox, oy, blocksPerPixel);
        lastView = view;
        drawMap(view, scope.range());
        textured(overlay(scope.on()), 0, 0, SIZE, SIZE);

        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

        // the antenna's sector, as a fan of thin wedges
        float start = scope.beam() - scope.heading() - scope.beamHalf(), end = start + 2 * scope.beamHalf();
        for (float a = start; a < end; a += 5F) {
            float a0 = a * Mth.DEG_TO_RAD, a1 = Math.min(a + 5F, end) * Mth.DEG_TO_RAD;
            quad(buffer, 0x28000000 | GREEN & 0xFFFFFF, ox, oy, ox + radius * Mth.sin(a0), oy - radius * Mth.cos(a0),
                    ox + radius * Mth.sin(a1), oy - radius * Mth.cos(a1), ox, oy);
        }

        // dashed circle: how far the server shows the world around the scope
        float viewRadius = ((OptionsAccessor) Minecraft.getInstance().options).ultimaratio$serverRenderDistance() * 16
                / blocksPerPixel;
        for (int deg = 0; deg < 360; deg += 8) {
            float from = deg * Mth.DEG_TO_RAD, to = (deg + 4) * Mth.DEG_TO_RAD;
            line(buffer, ox + viewRadius * Mth.sin(from), oy - viewRadius * Mth.cos(from),
                    ox + viewRadius * Mth.sin(to), oy - viewRadius * Mth.cos(to), 0xB0FFFFFF);
        }

        float bombX = 0, bombY = 0;
        for (var c : contacts) {
            float x = view.screenX(c.x(), c.z()), y = view.screenY(c.x(), c.z());
            switch (c.kind()) {
                case FighterRadar.MISSILE -> diamond(buffer, x, y, 3 * UI, 0xFF40E0FF);
                case FighterRadar.BOMB -> {
                    bombX = x;
                    bombY = y;
                    diamond(buffer, x, y, 2 * UI, 0xFFFFFFFF);
                }
                case FighterRadar.IMPACT -> {
                    dashed(buffer, bombX, bombY, x, y, 0xFFFF9020);
                    cross(buffer, x, y, 0xFFFF9020);
                }
                default -> {
                }
            }
        }
        // radar blocks: the bare picture, no heading tape
        if (scope.vehicle()) {
            compass(buffer, scope.heading());
        }
        frame(buffer);
        if (scope.vehicle()) {
            // own vehicle, GTA style: a white arrow head notched at the back, nose up (the picture is heading up)
            float h = 2.5F * UI, w = 1.75F * UI, o = 0.5F * UI, y = oy;
            quad(buffer, 0xFF000000, ox, y - h - o, ox - w - o, y + h + 0.6F * o, ox, y + 0.4F * h, ox + w + o, y + h + 0.6F * o);
            quad(buffer, 0xFFFFFFFF, ox, y - h, ox - w, y + h, ox, y + 0.4F * h, ox + w, y + h);
        } else {
            // ground radar: a small white dot
            for (int deg = 0; deg < 360; deg += 30) {
                float a0 = deg * Mth.DEG_TO_RAD, a1 = (deg + 30) * Mth.DEG_TO_RAD, r = 1.2F * UI;
                quad(buffer, 0xFFFFFFFF, ox, oy, ox + r * Mth.sin(a0), oy - r * Mth.cos(a0),
                        ox + r * Mth.sin(a1), oy - r * Mth.cos(a1), ox, oy);
            }
        }
        BufferUploader.drawWithShader(buffer.end());

        var locked = ClientEventHandler.lockingEntityVehicle != null
                ? ClientEventHandler.lockingEntityVehicle
                : ClientEventHandler.seekingEntityVehicle;
        for (var c : contacts) {
            if (c.kind() >= 0 && c.kind() <= FighterRadar.FRIENDLY) {
                float x = view.screenX(c.x(), c.z()) - DOT / 2F, y = view.screenY(c.x(), c.z()) - DOT / 2F;
                // a picked track gets the same small red square as a locked one
                boolean held = locked != null && locked.getId() == c.id() || c.id() == scope.lock() || c.id() == selected;
                textured(dot(c.kind() + (held ? DOTS.length : 0)), x, y, DOT, DOT);
            }
        }
        if (scope.vehicle()) {
            position(at);
        }
        graduation(scope.range(), ox, oy, radius, -45F);
    }

    /**
     * The fighter's picture: a black sector {@code cone} degrees each side of the nose, the RWR's size and style (on the
     * HUD nothing around it), with air contacts and the pilot's own missiles only.
     */
    private static void drawSector(Scope scope, boolean hud) {
        VehicleEntity jet = pilotedJet();
        if (jet == null) {
            return;
        }
        float cone = FighterRadar.cone(jet);
        int width = hud ? HUD_SECTOR_WIDTH : RWR_SIZE;
        apexX = width / 2F;
        sectorRadius = hud ? 112F : Math.min(110F, (RWR_SIZE / 2F - 2) / Mth.sin(cone * Mth.DEG_TO_RAD));
        // under the range on the HUD (level with the RWR); on the cockpit display, between its two rows of figures
        apexY = sectorRadius + (hud ? 8 : 22);
        boolean booting = scope.boot() >= 0;
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        if (booting) {
            sectorBoot(buffer, scope.boot(), cone);
        } else if (scope.on()) {
            sector(buffer, cone, 1F);
        }
        float yaw = (scope.heading() - 180F) * Mth.DEG_TO_RAD;
        float blocksPerPixel = (float) scope.range() / sectorRadius;
        View view = new View(scope.at().x, scope.at().z, Mth.sin(yaw), Mth.cos(yaw), apexX, apexY, blocksPerPixel);
        FighterRadar.Contact held = null;
        int tracks = 0;
        if (!booting && scope.on()) {
            // a mechanical antenna (other mods' jets) shows where it is looking; an AESA sees the whole sector at once
            if (!FighterRadar.aesa(jet)) {
                ray(buffer, scope.beam() - scope.heading(), 0, sectorRadius, GREEN);
            }
            var locked = ClientEventHandler.lockingEntityVehicle != null
                    ? ClientEventHandler.lockingEntityVehicle
                    : ClientEventHandler.seekingEntityVehicle;
            for (var c : contacts) {
                if (c.kind() == FighterRadar.BOMB || c.kind() == FighterRadar.IMPACT) {
                    continue;
                }
                float x = view.screenX(c.x(), c.z()), y = view.screenY(c.x(), c.z());
                float right = x - apexX, ahead = apexY - y;
                // a held track may have left the sector since its last sweep (or the zoom leaves it out)
                if (Mth.sqrt(right * right + ahead * ahead) > sectorRadius
                        || Math.abs(Mth.atan2(right, ahead) * Mth.RAD_TO_DEG) > cone + 1) {
                    continue;
                }
                if (c.kind() <= FighterRadar.FRIENDLY) {
                    tracks++;
                }
                switch (c.kind()) {
                    case FighterRadar.HOSTILE -> rect(buffer, x - 2.5F, y - 2.5F, x + 2.5F, y + 2.5F, 0xFFFF4040);
                    case FighterRadar.NEUTRAL -> rect(buffer, x - 2.5F, y - 2.5F, x + 2.5F, y + 2.5F, 0xFFB0B0B0);
                    case FighterRadar.FRIENDLY -> disc(buffer, x, y, 3F, GREEN);
                    default -> diamond(buffer, x, y, 3F, 0xFF40E0FF);
                }
                if (locked != null && locked.getId() == c.id()) {
                    diamond(buffer, x, y, 7F, 0xFFFFFFFF);
                    held = c;
                }
            }
        }
        if (!hud) {
            RwrClient.frame(buffer, RWR_SIZE);
        }
        BufferUploader.drawWithShader(buffer.end());

        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        FogRenderer.setupNoFog();
        var font = Minecraft.getInstance().font;
        if (booting) {
            if (scope.boot() < 0.9F || System.currentTimeMillis() / 200 % 2 == 0) {
                String step = scope.boot() < 0.6F ? "RDR BIT" : scope.boot() < 0.9F ? "ANTENNA" : "READY";
                text(buffers, step, 4, apexY - 8, 1F);
                String percent = (int) (scope.boot() * 100) + "%";
                text(buffers, percent, width - 4 - font.width(percent), apexY - 8, 1F);
            }
        } else if (!scope.on()) {
            text(buffers, "RADAR OFF", 6, 6, 1F);
        } else {
            String range = distance(scope.range());
            if (hud) {
                text(buffers, range, width - 3 - font.width(range), 3, 1F);
            } else {
                // the cockpit display is small on screen and has no HUD around it: bigger figures, more of them
                float k = 1.5F;
                text(buffers, String.format(Locale.ROOT, "CAP %03d", Math.floorMod(Math.round(scope.heading()), 360)), 4, 4, k);
                text(buffers, range, RWR_SIZE - 4 - font.width(range) * k, 4, k);
                if (held != null) {
                    text(buffers, distance(scope.at().distanceTo(new Vec3(held.x(), held.y(), held.z()))), 4, 99, k);
                    String altitude = "ALT " + Math.round(held.y());
                    text(buffers, altitude, RWR_SIZE - 4 - font.width(altitude) * k, 99, k);
                    Integer speed = speeds.get(held.id());
                    if (speed != null) {
                        String kmh = speed + " km/h";
                        text(buffers, kmh, (RWR_SIZE - font.width(kmh) * k) / 2, 113, k);
                    }
                } else if (tracks > 0) {
                    String count = tracks + (tracks == 1 ? " CONTACT" : " CONTACTS");
                    text(buffers, count, (RWR_SIZE - font.width(count) * k) / 2, 106, k);
                }
            }
        }
        buffers.endBatch();
    }

    /** "640 m", "1.2 km", "2 km". */
    private static String distance(double blocks) {
        return blocks >= 1000
                ? String.format(Locale.ROOT, "%.1f km", blocks / 1000).replace(".0 ", " ") : Math.round(blocks) + " m";
    }

    /** The sector's dark face, a range arc every quarter and a line every 15 degrees; {@code grow} 0 to 1 opens it. */
    private static void sector(BufferBuilder buffer, float cone, float grow) {
        int line = 0x90000000 | GREEN & 0xFFFFFF;
        float open = cone * grow;
        for (float a = -open; a < open; a += 5F) {
            float a0 = a * Mth.DEG_TO_RAD, a1 = Math.min(a + 5F, open) * Mth.DEG_TO_RAD;
            quad(buffer, RwrClient.BACKING, apexX, apexY,
                    apexX + sectorRadius * Mth.sin(a0), apexY - sectorRadius * Mth.cos(a0),
                    apexX + sectorRadius * Mth.sin(a1), apexY - sectorRadius * Mth.cos(a1), apexX, apexY);
        }
        for (int k = 1; k <= 4; k++) {
            arc(buffer, sectorRadius * k / 4, -open, open, line);
        }
        for (float a = -cone; a <= cone; a += 15F) {
            if (Math.abs(a) <= open) {
                ray(buffer, a, 0, sectorRadius, line);
            }
        }
    }

    /**
     * Start-up of the sector: it opens from the nose like a fan, its arcs light up from the apex, then a test beam goes
     * from edge to edge and back.
     */
    private static void sectorBoot(BufferBuilder buffer, float progress, float cone) {
        sector(buffer, cone, Mth.clamp(progress / 0.3F, 0F, 1F));
        for (int k = 1; k <= 4; k++) {
            float lit = (progress - 0.3F - (k - 1) * 0.07F) / 0.07F;
            if (lit > 0 && lit < 1) {
                arc(buffer, sectorRadius * k / 4, -cone, cone, 0xFFFFFFFF);
            }
        }
        if (progress > 0.6F && progress < 0.9F) {
            float phase = (progress - 0.6F) / 0.3F * 2;
            ray(buffer, -cone + 2 * cone * (phase < 1 ? phase : 2 - phase), 0, sectorRadius, GREEN);
        }
    }

    private static void ray(BufferBuilder buffer, float degrees, float from, float to, int argb) {
        float sin = Mth.sin(degrees * Mth.DEG_TO_RAD), cos = Mth.cos(degrees * Mth.DEG_TO_RAD);
        line(buffer, apexX + from * sin, apexY - from * cos, apexX + to * sin, apexY - to * cos, argb);
    }

    private static void arc(BufferBuilder buffer, float r, float from, float to, int argb) {
        for (float a = from; a < to; a += 5F) {
            float a0 = a * Mth.DEG_TO_RAD, a1 = Math.min(a + 5F, to) * Mth.DEG_TO_RAD;
            line(buffer, apexX + r * Mth.sin(a0), apexY - r * Mth.cos(a0), apexX + r * Mth.sin(a1), apexY - r * Mth.cos(a1), argb);
        }
    }

    private static void disc(BufferBuilder buffer, float x, float y, float r, int argb) {
        for (int deg = 0; deg < 360; deg += 45) {
            float a = deg * Mth.DEG_TO_RAD, b = (deg + 45) * Mth.DEG_TO_RAD;
            quad(buffer, argb, x, y, x + r * Mth.sin(a), y - r * Mth.cos(a), x + r * Mth.sin(b), y - r * Mth.cos(b), x, y);
        }
    }

    /** Radar off: nothing but the frame and "RADAR OFF" in the top left corner. */
    private static void off() {
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        frame(buffer);
        BufferUploader.drawWithShader(buffer.end());
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        FogRenderer.setupNoFog();
        text(buffers, "RADAR OFF", 6 * UI, 6 * UI, 1.2F * UI);
        buffers.endBatch();
    }

    /** Self test lines of the warm-up screen, each with its status column. */
    private static final String[] BOOT_LINES = {"POWER", "CPU", "MEMORY", "ANTENNA", "TX / RX", "COOLING", "IFF"};

    /**
     * A truck's warm-up screen ({@code progress} 0 to 1 over {@code ticks}, its deploy clip): a flash at power on, the self test lines
     * coming one by one, a bar and the seconds left.
     */
    private static void boot(float progress, int ticks) {
        Minecraft minecraft = Minecraft.getInstance();
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        if (progress < 0.04F) {
            rect(buffer, 0, 0, SIZE, SIZE, (int) ((1 - progress / 0.04F) * 160) << 24 | GREEN & 0xFFFFFF);
        }
        float barX = 16 * UI, barY = 110 * UI, barW = SIZE - 32 * UI, barH = 4 * UI;
        rect(buffer, barX, barY, barX + barW, barY + barH, 0x40000000 | GREEN & 0xFFFFFF);
        rect(buffer, barX, barY, barX + barW * progress, barY + barH, GREEN);
        frame(buffer);
        BufferUploader.drawWithShader(buffer.end());

        boolean blink = System.currentTimeMillis() / 400 % 2 == 0;
        float scale = 0.9F * UI;
        var buffers = minecraft.renderBuffers().bufferSource();
        FogRenderer.setupNoFog();
        text(buffers, "RADAR", 16 * UI, 8 * UI, 1.2F * UI);
        for (int i = 0; i < BOOT_LINES.length; i++) {
            float shown = 0.05F + i * 0.12F;
            if (progress < shown) {
                break;
            }
            float y = (24 + i * 10) * UI;
            text(buffers, BOOT_LINES[i], 16 * UI, y, scale);
            text(buffers, progress >= shown + 0.08F ? "OK" : blink ? "..." : "", 88 * UI, y, scale);
        }
        int left = Mth.ceil((1 - progress) * ticks / 20F);
        text(buffers, progress >= 0.95F ? (blink ? "READY" : "") : "STANDBY  " + left + " s", 16 * UI, 100 * UI, scale);
        buffers.endBatch();
    }

    static void text(net.minecraft.client.renderer.MultiBufferSource buffers, String text, float x, float y, float scale) {
        Matrix4f pose = new Matrix4f().translation(x, y, 0).scale(scale, scale, 1);
        Minecraft.getInstance().font.drawInBatch(text, 0, 0, GREEN, true, pose, buffers, Font.DisplayMode.NORMAL, 0,
                LightTexture.FULL_BRIGHT);
    }

    /** The distance of each range ring, written where the ring meets a line {@code bearing} degrees off the picture's up. */
    private static void graduation(double range, float ox, float oy, float radius, float bearing) {
        Minecraft minecraft = Minecraft.getInstance();
        float scale = 0.7F * UI, sin = Mth.sin(bearing * Mth.DEG_TO_RAD), cos = Mth.cos(bearing * Mth.DEG_TO_RAD);
        var buffers = minecraft.renderBuffers().bufferSource();
        FogRenderer.setupNoFog();
        for (int k = 1; k <= 4; k++) {
            double blocks = range * k / 4;
            String label = blocks >= 1000
                    ? String.format(Locale.ROOT, "%.1f km", blocks / 1000).replace(".0 ", " ") : Math.round(blocks) + " m";
            float r = radius * k / 4;
            Matrix4f pose = new Matrix4f().translation(ox + r * sin + UI, oy - r * cos - minecraft.font.lineHeight * scale, 0)
                    .scale(scale, scale, 1);
            minecraft.font.drawInBatch(label, 0, 0, GREEN, true, pose, buffers, Font.DisplayMode.NORMAL, 0,
                    LightTexture.FULL_BRIGHT);
        }
        buffers.endBatch();
    }

    /** Own X and Z (block position; the HUD already gives the altitude) in the bottom left corner. Drawn last: text resets the blending. */
    private static void position(Vec3 at) {
        Minecraft minecraft = Minecraft.getInstance();
        String[] lines = {"X " + Mth.floor(at.x), "Z " + Mth.floor(at.z)};
        float scale = 0.8F * UI;
        int step = minecraft.font.lineHeight + 1;
        Matrix4f pose = new Matrix4f().translation(4 * UI, SIZE - 4 * UI - lines.length * step * scale, 0)
                .scale(scale, scale, 1);
        var buffers = minecraft.renderBuffers().bufferSource();
        // the text shader fogs by distance, and this picture's pixels are "far"
        FogRenderer.setupNoFog();
        for (int i = 0; i < lines.length; i++) {
            minecraft.font.drawInBatch(lines[i], 0, i * step, GREEN, true, pose, buffers, Font.DisplayMode.NORMAL, 0,
                    LightTexture.FULL_BRIGHT);
        }
        buffers.endBatch();
    }

    /** Ace Combat style outline: a thin light green border, the same all around. */
    static void frame(BufferBuilder buffer) {
        int color = 0x80A0FFB0;
        float thin = UI;
        rect(buffer, 0, 0, SIZE, thin, color);
        rect(buffer, 0, SIZE - thin, SIZE, SIZE, color);
        rect(buffer, 0, thin, thin, SIZE - thin, color);
        rect(buffer, SIZE - thin, thin, SIZE, SIZE - thin, color);
    }

    private static void rect(BufferBuilder buffer, float x0, float y0, float x1, float y1, int color) {
        quad(buffer, color, x0, y0, x0, y1, x1, y1, x1, y0);
    }

    /** N, E, S, W as strokes in a unit box: x0, y0, x1, y1 each. */
    private static final float[][] CARDINALS = {
            {0, 1, 0, 0, 0, 0, 1, 1, 1, 1, 1, 0},
            {1, 0, 0, 0, 0, 0, 0, 1, 0, 1, 1, 1, 0, .5F, .7F, .5F},
            {1, 0, 0, 0, 0, 0, 0, .5F, 0, .5F, 1, .5F, 1, .5F, 1, 1, 1, 1, 0, 1},
            {0, 0, .25F, 1, .25F, 1, .5F, .4F, .5F, .4F, .75F, 1, .75F, 1, 1, 0},
    };

    /** Heading tape across the top: a tick every 10 degrees, longer every 30, doubled and lettered at the cardinals. */
    private static void compass(BufferBuilder buffer, float heading) {
        int color = 0x90000000 | GREEN & 0xFFFFFF;
        float perDegree = SIZE / 120F;
        for (int bearing = 0; bearing < 360; bearing += 10) {
            float off = Mth.wrapDegrees(bearing - heading);
            if (Math.abs(off) > 55) {
                continue;
            }
            float x = MID + off * perDegree;
            if (bearing % 90 == 0) {
                line(buffer, x - UI, 0, x - UI, 7 * UI, color);
                line(buffer, x + UI, 0, x + UI, 7 * UI, color);
                float[] strokes = CARDINALS[bearing / 90];
                for (int i = 0; i < strokes.length; i += 4) {
                    line(buffer, x + (strokes[i] - .5F) * 4 * UI, (9 + strokes[i + 1] * 6) * UI,
                            x + (strokes[i + 2] - .5F) * 4 * UI, (9 + strokes[i + 3] * 6) * UI, color);
                }
            } else {
                line(buffer, x, 0, x, (bearing % 30 == 0 ? 6 : 3.5F) * UI, color);
            }
        }
        // the nose's own heading
        line(buffer, MID, 17 * UI, MID - 2 * UI, 20 * UI, color);
        line(buffer, MID, 17 * UI, MID + 2 * UI, 20 * UI, color);
    }

    /** SBW's tactical map tiles (256 x 256 blocks, 1 pixel per block), turned and scaled by their four corners. */
    private static void drawMap(View view, double range) {
        int tile = TacticalMapCache.TILE_SIZE;
        // farthest point of the picture from its centre: a corner
        int reach = (int) (range * 1.5);
        for (var pos : TacticalMapCache.INSTANCE.getVisibleTiles((int) view.x(), (int) view.z(), reach)) {
            double x0 = (double) pos.getRx() * tile, z0 = (double) pos.getRz() * tile, x1 = x0 + tile, z1 = z0 + tile;
            float ax = view.screenX(x0, z0), ay = view.screenY(x0, z0), bx = view.screenX(x0, z1), by = view.screenY(x0, z1);
            float cx = view.screenX(x1, z1), cy = view.screenY(x1, z1), dx = view.screenX(x1, z0), dy = view.screenY(x1, z0);
            if (Math.max(Math.max(ax, bx), Math.max(cx, dx)) < 0 || Math.min(Math.min(ax, bx), Math.min(cx, dx)) > SIZE
                    || Math.max(Math.max(ay, by), Math.max(cy, dy)) < 0 || Math.min(Math.min(ay, by), Math.min(cy, dy)) > SIZE) {
                continue;
            }
            ResourceLocation texture = TacticalMapCache.INSTANCE.getTileTexture(pos.getRx(), pos.getRz());
            if (texture != null) {
                textured(texture, ax, ay, bx, by, cx, cy, dx, dy);
            }
        }
    }

    /** The ground radars' fixed shading, drawn once per state: a range ring every quarter; radar on, darker outside the range. */
    private static ResourceLocation overlay(boolean on) {
        int state = on ? 1 : 0;
        if (OVERLAYS[state] != null) {
            return OVERLAYS[state];
        }
        DynamicTexture overlay = new DynamicTexture(SIZE, SIZE, false);
        float width = LINE;
        for (int i = 0; i < SIZE * SIZE; i++) {
            float range = Mth.sqrt((i % SIZE - MID) * (i % SIZE - MID) + (MID - i / SIZE) * (MID - i / SIZE));
            float light = !on || range <= GROUND_RADIUS ? 0.75F : 0.3F;
            boolean line = range > width && range <= GROUND_RADIUS + width && range % (GROUND_RADIUS / 4) < width;
            float alpha = line ? 1 - 0.4F * light : 1 - light;
            float green = line ? 0.6F / alpha : 0F;
            // NativeImage is ABGR
            overlay.getPixels().setPixelRGBA(i % SIZE, i / SIZE, (int) (alpha * 255) << 24
                    | (int) (green * (GREEN & 255)) << 16 | (int) (green * (GREEN >> 8 & 255)) << 8
                    | (int) (green * (GREEN >> 16 & 255)));
        }
        overlay.upload();
        OVERLAYS[state] = new ResourceLocation(UltimaRatio.MODID, "fighter_radar_overlay_" + state);
        Minecraft.getInstance().getTextureManager().register(OVERLAYS[state], overlay);
        return OVERLAYS[state];
    }

    static ResourceLocation dot(int index) {
        if (dots == null) {
            dots = new ResourceLocation[DOTS.length * 2];
            for (int i = 0; i < dots.length; i++) {
                dots[i] = new ResourceLocation(UltimaRatio.MODID, "textures/radar/" + DOTS[i % DOTS.length]
                        + "_dot_radar" + (i < DOTS.length ? "" : "_select") + ".png");
            }
        }
        return dots[index];
    }

    static void textured(ResourceLocation texture, float x, float y, float width, float height) {
        textured(texture, x, y, x, y + height, x + width, y + height, x + width, y);
    }

    /** One textured quad; corners in the order top left, bottom left, bottom right, top right of the texture. */
    static void textured(ResourceLocation texture, float ax, float ay, float bx, float by,
                                 float cx, float cy, float dx, float dy) {
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderTexture(0, texture);
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        buffer.vertex(ax, ay, 0).uv(0, 0).endVertex();
        buffer.vertex(bx, by, 0).uv(0, 1).endVertex();
        buffer.vertex(cx, cy, 0).uv(1, 1).endVertex();
        buffer.vertex(dx, dy, 0).uv(1, 0).endVertex();
        BufferUploader.drawWithShader(buffer.end());
    }

    /** One quad of an ARGB colour. */
    static void quad(BufferBuilder buffer, int argb, float... xy) {
        for (int i = 0; i < 8; i += 2) {
            buffer.vertex(xy[i], xy[i + 1], 0).color(argb >> 16 & 255, argb >> 8 & 255, argb & 255, argb >>> 24).endVertex();
        }
    }

    static void line(BufferBuilder buffer, float x0, float y0, float x1, float y1, int argb) {
        float length = Math.max(0.001F, Mth.sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0)));
        float nx = (y0 - y1) / length * LINE / 2F, ny = (x1 - x0) / length * LINE / 2F;
        quad(buffer, argb, x0 + nx, y0 + ny, x0 - nx, y0 - ny, x1 - nx, y1 - ny, x1 + nx, y1 + ny);
    }

    /** Dashed, so the map stays readable under it. */
    static void dashed(BufferBuilder buffer, float x0, float y0, float x1, float y1, int argb) {
        float length = Mth.sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0));
        float dash = 2 * UI;
        // capped: a point far off the picture must not emit thousands of dashes
        for (float d = 0; d < Math.min(length, 2 * SIZE); d += 2 * dash) {
            float a = d / length, b = Math.min(length, d + dash) / length;
            line(buffer, x0 + (x1 - x0) * a, y0 + (y1 - y0) * a, x0 + (x1 - x0) * b, y0 + (y1 - y0) * b, argb);
        }
    }

    static void cross(BufferBuilder buffer, float x, float y, int argb) {
        float r = 3 * UI;
        line(buffer, x - r, y - r, x + r, y + r, argb);
        line(buffer, x - r, y + r, x + r, y - r, argb);
    }

    /** Hollow diamond of radius r. */
    static void diamond(BufferBuilder buffer, float x, float y, float r, int argb) {
        line(buffer, x - r, y, x, y - r, argb);
        line(buffer, x, y - r, x + r, y, argb);
        line(buffer, x + r, y, x, y + r, argb);
        line(buffer, x, y + r, x - r, y, argb);
    }

    /** What a jet's cockpit display shows; an F tap switches. */
    private static final int SCREEN_RADAR = 1, SCREEN_RWR = 2;
    /** shortcut: the choice lasts until the game closes, move it to a client config if that annoys. */
    private static int screen = SCREEN_RADAR;
    /** shortcut: like screen, the radar trucks' picture on/off lasts until the game closes. */
    private static boolean groundDisplay = false;
    /** shortcut: like screen, hiding the aircraft's RWR and radar on the HUD lasts until the game closes. */
    private static boolean hudHidden;

    /**
     * Where the A400M's ramp button is, under a vehicle's inventory: radar switch and third-person picture for the jet
     * being piloted; radar switch and tactical map (no terminal needed) for radar trucks; auto fire switch for the MAMBA
     * and VL MICA; tactical map for other radar vehicles. Under a radar block's screen: its on/off switch.
     */
    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        toggle = null;
        toggleLabel = null;
        lockButton = null;
        blockRadar = event.getScreen() instanceof FuMO25Screen ? lookedAtRadar() : null;
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)) {
            return;
        }
        List<Button> row = new ArrayList<>();
        // every label a button can show, so the row keeps one width whatever the state
        List<Component> labels = new ArrayList<>();
        boolean below = false;
        if (blockRadar != null) {
            BlockPos pos = blockRadar;
            row.add(toggleButton(() -> {
                        ModNetwork.CHANNEL.sendToServer(new RadarBlockToggleMessage(pos));
                        switchClick();
                    },
                    () -> radarLabel(Minecraft.getInstance().level.getBlockEntity(pos) instanceof Gf300BlockEntity radar
                            && radar.isEnabled())));
            labels.add(radarLabel(true));
            labels.add(radarLabel(false));
            row.add(lockButton(() -> Minecraft.getInstance().level.getBlockEntity(pos) instanceof Gf300BlockEntity radar
                    ? radar.lockTarget() : -1));
            labels.add(lockLabel(true));
            labels.add(lockLabel(false));
            row.add(skyButton(() -> RadarSkyClient.shown(pos), () -> RadarSkyClient.toggle(pos)));
            labels.add(skyLabel(true));
            labels.add(skyLabel(false));
        } else if (screen.getMenu() instanceof AbstractVehicleContainerMenu menu && menu.getVehicle() != null) {
            VehicleEntity vehicle = menu.getVehicle();
            // radar on/off and the picture or screen are on F (hold / tap); the picture's tooltip says so
            if (vehicle instanceof RadarVehicleEntity truck) {
                row.add(lockButton(truck::lockTarget));
                labels.add(lockLabel(true));
                labels.add(lockLabel(false));
                row.add(skyButton(() -> RadarSkyClient.shown(truck), () -> RadarSkyClient.toggle(truck)));
                labels.add(skyLabel(true));
                labels.add(skyLabel(false));
                // its picture takes the left side
                below = true;
            } else if (vehicle instanceof MambaEntity battery && battery.canAutoFire()) {
                Runnable send = () -> ModNetwork.CHANNEL.sendToServer(new FighterRadarToggleMessage(vehicle.getId()));
                row.add(toggleButton(send, () -> autoLabel(battery.isAuto() ? battery.autoTargets() : -1)));
                for (int mode = -1; mode <= MambaEntity.AUTO_MISSILES; mode++) {
                    labels.add(autoLabel(mode));
                }
                // its label is long: under the inventory rather than beside it
                below = true;
            }
        }
        layout(event, screen, row, labels, below);
    }

    /**
     * Buttons of one width (the widest label + margins, vanilla height) stacked 2 px apart in a column beside the
     * screen: left of it (the HUD picture is on the right), else right; under it when
     * neither side has room, or when {@code below}.
     */
    private static void layout(ScreenEvent.Init.Post event, AbstractContainerScreen<?> screen, List<Button> buttons,
                               List<Component> labels, boolean below) {
        if (buttons.isEmpty()) {
            return;
        }
        var font = Minecraft.getInstance().font;
        int width = 0;
        for (Component label : labels) {
            width = Math.max(width, font.width(label) + 12);
        }
        int gap = 2, height = 20;
        int rightX = screen.getGuiLeft() + screen.getXSize() + 4, leftX = screen.getGuiLeft() - 4 - width;
        boolean rightFits = rightX + width <= screen.width - 2, leftFits = leftX >= 2;
        int x = leftFits || !rightFits ? leftX : rightX, y = screen.getGuiTop();
        if (below || !rightFits && !leftFits) {
            // no side room: a compact column under the screen, centred
            x = screen.getGuiLeft() + (screen.getXSize() - width) / 2;
            y = Math.min(screen.getGuiTop() + screen.getYSize() + 4, screen.height - buttons.size() * (height + gap));
        }
        for (Button b : buttons) {
            b.setWidth(width);
            b.setPosition(x, y);
            event.addListener(b);
            y += height + gap;
        }
    }

    /** The radar's switch, as heard by whoever flips it (on top of the motor and SBW's radar sounds). */
    private static void switchClick() {
        Minecraft.getInstance().getSoundManager().play(
                net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(com.nokosse.ultimaratio.init.ModSounds.RADAR_SWITCH.get(), 1F));
    }

    private static Button toggleButton(Runnable send, Supplier<Component> label) {
        toggleLabel = label;
        toggle = Button.builder(label.get(), b -> send.run()).build();
        return toggle;
    }

    /** Lock the picked track, or (radar locked) turn again. */
    private static Button lockButton(IntSupplier lock) {
        lockOf = lock;
        lockButton = Button.builder(lockLabel(false),
                b -> ModNetwork.CHANNEL.sendToServer(new RadarLockMessage(lock.getAsInt() >= 0 ? -1 : selected))).build();
        return lockButton;
    }

    /** Shows or hides the radar's sky cone in the world (RadarSkyClient), with a tooltip saying what it is. */
    private static Button skyButton(java.util.function.BooleanSupplier shown, Runnable toggle) {
        Button button = Button.builder(skyLabel(shown.getAsBoolean()), b -> {
            toggle.run();
            b.setMessage(skyLabel(shown.getAsBoolean()));
        }).build();
        button.setTooltip(Tooltip.create(Component.translatable("gui.ultimaratio.radar.sky.tooltip")));
        return button;
    }

    private static Component skyLabel(boolean shown) {
        return CommonComponents.optionStatus(Component.translatable("gui.ultimaratio.radar.sky"), shown);
    }

    private static Component lockLabel(boolean locked) {
        return Component.translatable(locked ? "gui.ultimaratio.radar.unlock" : "gui.ultimaratio.radar.lock");
    }

    private static Component radarLabel(boolean on) {
        return Component.translatable(on ? "gui.ultimaratio.radar.off" : "gui.ultimaratio.radar.on");
    }

    /** The FuMO-25 screen also opens for the GF300, GM400 and Giraffe 1X: the block the player clicked tells them apart. */
    private static BlockPos lookedAtRadar() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockState state = minecraft.level.getBlockState(hit.getBlockPos());
            if (state.getBlock() instanceof Gf300Block) {
                return Gf300Block.controllerPos(hit.getBlockPos(), state);
            }
        }
        return null;
    }

    /** Radar (radar jets only) and RWR, back and forth; the screen is never blank. */
    private static void nextScreen() {
        screen = screen == SCREEN_RWR && pilotedJet() != null ? SCREEN_RADAR : SCREEN_RWR;
    }

    /** The battery's auto fire as it stands (-1: off, else MambaEntity.AUTO_*); a press steps to the next. */
    /** The MAMBA and VL MICA screens: a small "i" box left of the inventory, its tooltip gives every spec of the automatic mode. */
    private static void autoHelpBox(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)
                || !(screen.getMenu() instanceof AbstractVehicleContainerMenu menu)
                || !(menu.getVehicle() instanceof MambaEntity battery) || !battery.canAutoFire()) {
            return;
        }
        int x = screen.getGuiLeft() - 16, y = screen.getGuiTop() + 4;
        var g = event.getGuiGraphics();
        var font = Minecraft.getInstance().font;
        boolean hover = event.getMouseX() >= x && event.getMouseX() < x + 12 && event.getMouseY() >= y && event.getMouseY() < y + 12;
        g.fill(x, y, x + 12, y + 12, 0xFF000000);
        g.fill(x + 1, y + 1, x + 11, y + 11, hover ? 0xFF5577DD : 0xFF3355AA);
        g.drawCenteredString(font, "i", x + 6, y + 2, 0xFFFFFF);
        if (hover) {
            String kind = battery instanceof com.nokosse.ultimaratio.entity.VlMicaEntity ? "vl_mica" : "mamba";
            List<net.minecraft.util.FormattedCharSequence> lines = new ArrayList<>(
                    font.split(Component.translatable("gui.ultimaratio.auto.help.title").withStyle(net.minecraft.ChatFormatting.AQUA), 220));
            for (String part : new String[]{"when", "targets", "range", "rate", "owner"}) {
                lines.addAll(font.split(Component.translatable("gui.ultimaratio.auto.help." + kind + "." + part,
                        (int) battery.autoRange(), UltimaRatioConfig.SAMPT_MIN_TARGET_HEIGHT.get().intValue()), 220));
            }
            g.renderTooltip(font, lines, event.getMouseX(), event.getMouseY());
        }
    }

    private static Component autoLabel(int mode) {
        return Component.translatable("gui.ultimaratio.auto." + switch (mode) {
            case MambaEntity.AUTO_BOTH -> "both";
            case MambaEntity.AUTO_AIRCRAFT -> "aircraft";
            case MambaEntity.AUTO_MISSILES -> "missiles";
            default -> "none";
        });
    }

    @SubscribeEvent
    public static void onScreenRender(ScreenEvent.Render.Pre event) {
        if (toggle != null && toggleLabel != null) {
            toggle.setMessage(toggleLabel.get());
        }
        if (lockButton != null) {
            boolean locked = lockOf.getAsInt() >= 0;
            lockButton.setMessage(lockLabel(locked));
            lockButton.active = locked || contacts.stream().anyMatch(c -> c.id() == selected);
        }
    }

    /**
     * Where a ground radar's picture sits in the open screen ({left, top, size}), else null: over the FuMO-25's own scope
     * for a radar block, left of the inventory for a radar truck.
     */
    private static int[] pictureRect(Screen screen) {
        if (!(screen instanceof AbstractContainerScreen<?> container)) {
            return null;
        }
        if (blockRadar != null && screen instanceof FuMO25Screen) {
            return new int[]{container.getGuiLeft() + BLOCK_PICTURE_X, container.getGuiTop() + BLOCK_PICTURE_Y, BLOCK_PICTURE};
        }
        if (container.getMenu() instanceof AbstractVehicleContainerMenu menu && menu.getVehicle() instanceof RadarVehicleEntity) {
            int size = Math.min(container.getYSize(), container.getGuiLeft() - 8);
            return size < 64 ? null : new int[]{container.getGuiLeft() - 4 - size, container.getGuiTop(), size};
        }
        return null;
    }

    /** Fighters and the A400M: a small "i" box left of the inventory, its tooltip says what F does (like the VAB-SAN's). */
    private static void aircraftHelp(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)
                || !(screen.getMenu() instanceof AbstractVehicleContainerMenu menu)) {
            return;
        }
        boolean fighter = menu.getVehicle() instanceof RafaleEntity;
        if (!fighter && !(menu.getVehicle() instanceof com.nokosse.ultimaratio.entity.A400mEntity)) {
            return;
        }
        int x = screen.getGuiLeft() - 16, y = screen.getGuiTop() + 4;
        var g = event.getGuiGraphics();
        var font = Minecraft.getInstance().font;
        boolean hover = event.getMouseX() >= x && event.getMouseX() < x + 12 && event.getMouseY() >= y && event.getMouseY() < y + 12;
        g.fill(x, y, x + 12, y + 12, 0xFF000000);
        g.fill(x + 1, y + 1, x + 11, y + 11, hover ? 0xFF5577DD : 0xFF3355AA);
        g.drawCenteredString(font, "i", x + 6, y + 2, 0xFFFFFF);
        if (hover) {
            var key = RADAR_KEY.getTranslatedKeyMessage();
            List<Component> lines = new ArrayList<>();
            lines.add(Component.translatable("gui.ultimaratio.aircraft.help.title").withStyle(net.minecraft.ChatFormatting.AQUA));
            if (fighter) {
                lines.add(Component.translatable("gui.ultimaratio.radar.help.hold", key));
            }
            lines.add(Component.translatable("gui.ultimaratio.aircraft.help.tap", key));
            lines.add(Component.translatable("gui.ultimaratio.aircraft.help.pick",
                    Minecraft.getInstance().options.keyDrop.getTranslatedKeyMessage(),
                    ModKeyMappings.VEHICLE_SEEK.getKey().getDisplayName()));
            if (fighter) {
                lines.add(Component.translatable("gui.ultimaratio.radar.help.zoom", key));
            }
            g.renderComponentTooltip(font, lines, event.getMouseX(), event.getMouseY());
        }
    }

    private static boolean overPicture(int[] rect, double x, double y) {
        return rect != null && x >= rect[0] && x < rect[0] + rect[2] && y >= rect[1] && y < rect[1] + rect[2];
    }

    @SubscribeEvent
    public static void onScreenRenderPost(ScreenEvent.Render.Post event) {
        aircraftHelp(event);
        autoHelpBox(event);
        int[] rect = pictureRect(event.getScreen());
        if (rect == null) {
            return;
        }
        var graphics = event.getGuiGraphics();
        graphics.blit(texture(), rect[0], rect[1], 0, 0, rect[2], rect[2], rect[2], rect[2]);
        RadarVehicleEntity truck = screenTruck();
        if (truck != null && !truck.isRadarDeployed() && overPicture(rect, event.getMouseX(), event.getMouseY())) {
            // radar truck switched off: what F does, since its buttons are gone
            var key = RADAR_KEY.getTranslatedKeyMessage();
            graphics.renderComponentTooltip(Minecraft.getInstance().font, List.of(
                    Component.translatable("gui.ultimaratio.radar.help.hold", key),
                    Component.translatable("gui.ultimaratio.radar.help.tap", key),
                    Component.translatable("gui.ultimaratio.radar.help.zoom", key),
                    Component.translatable("gui.ultimaratio.radar.help.click")), event.getMouseX(), event.getMouseY());
        }
        // the picked track's name, in white over its square
        if (lastView == null || selected < 0) {
            return;
        }
        var minecraft = Minecraft.getInstance();
        for (var c : contacts) {
            if (c.id() != selected) {
                continue;
            }
            float scale = (float) rect[2] / SIZE;
            int x = rect[0] + Math.round(lastView.screenX(c.x(), c.z()) * scale);
            int y = rect[1] + Math.round((lastView.screenY(c.x(), c.z()) - 0.8F * DOT) * scale) - minecraft.font.lineHeight - 1;
            graphics.drawCenteredString(minecraft.font, trackName(c), x, Math.max(rect[1] + 1, y), 0xFFFFFFFF);
        }
    }

    /** Wheel over a ground radar's picture: up zooms in, down zooms out (from all of the range to an eighth of it). */
    @SubscribeEvent
    public static void onScreenScroll(ScreenEvent.MouseScrolled.Pre event) {
        if (overPicture(pictureRect(event.getScreen()), event.getMouseX(), event.getMouseY())) {
            float step = event.getScrollDelta() > 0 ? 0.8F : 1.25F;
            if (blockRadar != null) {
                blockZoom = Mth.clamp(blockZoom * step, 0.125F, 1F);
            } else {
                vehicleZoom = Mth.clamp(vehicleZoom * step, 0.125F, 1F);
            }
            event.setCanceled(true);
        }
    }

    /** A click on a ground radar's picture picks the enemy or neutral track under the mouse (elsewhere: none). */
    @SubscribeEvent
    public static void onScreenClick(ScreenEvent.MouseButtonPressed.Pre event) {
        int[] rect = pictureRect(event.getScreen());
        if (!overPicture(rect, event.getMouseX(), event.getMouseY())) {
            return;
        }
        event.setCanceled(true);
        if (lastView == null) {
            return;
        }
        // into the picture's own pixels
        float px = (float) (event.getMouseX() - rect[0]) * SIZE / rect[2], py = (float) (event.getMouseY() - rect[1]) * SIZE / rect[2];
        float best = DOT * DOT;
        selected = -1;
        for (var c : contacts) {
            if (c.kind() != FighterRadar.HOSTILE && c.kind() != FighterRadar.NEUTRAL) {
                continue;
            }
            float dx = lastView.screenX(c.x(), c.z()) - px, dy = lastView.screenY(c.x(), c.z()) - py;
            if (dx * dx + dy * dy < best) {
                best = dx * dx + dy * dy;
                selected = c.id();
            }
        }
    }

    /**
     * On the HUD: the aircraft's RWR and radar (see onHud), a radar truck's picture unless hidden. Fighter: a green box on screen over every track.
     */
    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        var minecraft = Minecraft.getInstance();
        var options = minecraft.options;
        if (options.hideGui || minecraft.player == null) {
            return;
        }
        VehicleEntity jet = pilotedJet();
        var graphics = event.getGuiGraphics();
        if (jet != null && radarOn(jet)) {
            trackBoxes(graphics, event.getPartialTick());
        }
        // aircraft: RWR top left, radar top right (in first person the Rafale and F-35A use their cockpit display instead)
        VehicleEntity aircraft = RwrClient.aircraft();
        // radar fully off (not even warming up): no picture, the RWR is off with it
        boolean radarOff = aircraft instanceof RadarCarrier carrier && carrier.ultimaratio$hasRadar() && !carrier.ultimaratio$radarOn() && !carrier.ultimaratio$radarWarming();
        boolean air = aircraft != null && !radarOff && !hudHidden && onHud(aircraft);
        boolean truck = aircraft == null && groundDisplay
                && minecraft.player.getVehicle() instanceof RadarVehicleEntity radar && radar.isRadarDeployed();
        int width = event.getWindow().getGuiScaledWidth(), height = event.getWindow().getGuiScaledHeight();
        int size = Math.round(height * 0.335F / 1.75F), margin = Math.round(height * 0.025F);
        double scale = event.getWindow().getGuiScale();
        int crisp = (int) Math.round(height * 0.335F / 1.75F * scale);
        int edge = (int) Math.round(margin * scale);
        graphics.pose().pushPose();
        graphics.pose().scale((float) (1 / scale), (float) (1 / scale), 1F);
        if (air && rwrPicture != null) {
            hudPicture(graphics, RWR_TEXTURE, edge, edge, crisp);
        }
        if (air && jet != null) {
            // same pixel size as the RWR, on its wider picture
            int wide = crisp * HUD_SECTOR_WIDTH / RWR_SIZE;
            RenderSystem.enableBlend();
            graphics.setColor(1F, 1F, 1F, 0.75F);
            graphics.blit(texture(), event.getWindow().getWidth() - wide - edge, edge, 0, 0, wide, crisp, wide, crisp);
            graphics.setColor(1F, 1F, 1F, 1F);
        }
        graphics.pose().popPose();
        if (truck) {
            hudPicture(graphics, texture(), width - size - margin, margin, size);
        }
    }

    private static void hudPicture(GuiGraphics graphics, ResourceLocation picture, int x, int y, int size) {
        RenderSystem.enableBlend();
        graphics.setColor(1F, 1F, 1F, 0.75F);
        graphics.blit(picture, x, y, 0, 0, size, size, size, size);
        graphics.setColor(1F, 1F, 1F, 1F);
    }

    /** The track picked for the radar-guided missile (Q steps to the next): only it shows its data and can be locked; -1 none. */
    private static int picked = -1;

    public static int pickedTrack() {
        return picked;
    }

    @SubscribeEvent
    public static void pickTrack(TickEvent.ClientTickEvent event) {
        var minecraft = Minecraft.getInstance();
        if (event.phase != TickEvent.Phase.START || minecraft.level == null || minecraft.player == null) {
            return;
        }
        VehicleEntity jet = pilotedJet();
        var gun = jet == null || !radarOn(jet) ? null : jet.getGunData(minecraft.player);
        var seek = gun == null ? null : gun.get(GunProp.SEEK_WEAPON_INFO);
        if (seek == null || !seek.getCanGuidedByRadar() || !seek.getOnlyLockEntity()) {
            picked = -1;
            return;
        }
        double cone = seek.getSeekAngle();
        Vec3 nose = jet.getViewVector(1F);
        java.util.Map<Integer, Double> offNose = new java.util.HashMap<>();
        for (var c : contacts) {
            Entity e = c.kind() == FighterRadar.HOSTILE || c.kind() == FighterRadar.NEUTRAL ? trackEntity(c.id()) : null;
            if (!(e instanceof VehicleEntity) || UltimaRatioConfig.AIR_TO_AIR_NO_GROUND_LOCK.get()
                    && com.atsuishio.superbwarfare.tools.SeekTool.ON_GROUND_HEIGHT.test(e, 1.0)) {
                continue;
            }
            Vec3 to = new Vec3(c.x(), c.y(), c.z()).subtract(jet.position()).normalize();
            double angle = Math.toDegrees(Math.acos(Mth.clamp(nose.dot(to), -1, 1)));
            if (angle <= cone) {
                offNose.put(c.id(), angle);
            }
        }
        List<Integer> ids = offNose.keySet().stream().sorted(java.util.Comparator.comparing(offNose::get)).toList();
        // the pick holds while the lock key is down: a lock never jumps to another track
        boolean locking = ModKeyMappings.VEHICLE_SEEK.isDown();
        if (!locking && !ids.contains(picked)) {
            picked = ids.isEmpty() ? -1 : ids.get(0);
        }
        // Q (the drop key), as for the HARM: next track; never drops the held item from the cockpit
        while (minecraft.options.keyDrop.consumeClick()) {
            if (!locking && !ids.isEmpty()) {
                picked = ids.get((ids.indexOf(picked) + 1) % ids.size());
            }
        }
    }

    private static Entity trackEntity(int id) {
        var level = Minecraft.getInstance().level;
        Entity e = level.getEntity(id);
        if (e != null) {
            return e;
        }
        var entry = ClientSyncedEntityHandler.getSyncedEntry(level, id);
        return entry == null ? null : entry.getEntity();
    }

    /** The vehicle (or missile) by its type: never the pilot's name; unloaded, the type the server sent. */
    private static Component trackName(FighterRadar.Contact c) {
        Entity e = Minecraft.getInstance().level.getEntity(c.id());
        return e != null ? e.getRootVehicle().getType().getDescription()
                : c.type() >= 0 ? BuiltInRegistries.ENTITY_TYPE.byId(c.type()).getDescription() : Component.literal("?");
    }

    /**
     * A thin box where each enemy or neutral track is, as if it were in sight (it may be beyond view, behind a hill, in cloud).
     * With a track picked, it gets a larger box (red once locked) with name, distance, speed and altitude; the others go grey.
     */
    private static void trackBoxes(GuiGraphics graphics, float partialTick) {
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        VehicleEntity jet = pilotedJet();
        for (var c : contacts) {
            if (c.kind() != FighterRadar.HOSTILE && c.kind() != FighterRadar.NEUTRAL) {
                continue;
            }
            Entity e = level.getEntity(c.id());
            // vehicles only, not mobs or players (a track beyond view is known through SBW's synced entities)
            if (!(trackEntity(c.id()) instanceof VehicleEntity)) {
                continue;
            }
            Vec3 at = e != null ? e.getPosition(partialTick).add(0, e.getBbHeight() / 2, 0) : new Vec3(c.x(), c.y(), c.z());
            Vec3 point = VectorToolKt.worldToScreen(at);
            // behind the camera
            if (point.z <= 0) {
                continue;
            }
            boolean chosen = c.id() == picked;
            var locked = ClientEventHandler.lockingEntityVehicle;
            int color = chosen ? locked != null && locked.getId() == c.id() ? 0xFFFF4040 : GREEN
                    : picked < 0 ? GREEN : 0xFF8A8A8A;
            int reach = chosen ? 10 : picked < 0 ? 6 : 5;
            // one screen pixel thick whatever the GUI scale
            double scale = minecraft.getWindow().getGuiScale();
            int x = (int) Math.round(point.x * scale), y = (int) Math.round(point.y * scale), half = (int) Math.round(reach * scale);
            graphics.pose().pushPose();
            graphics.pose().scale((float) (1 / scale), (float) (1 / scale), 1F);
            graphics.renderOutline(x - half, y - half, 2 * half, 2 * half, color);
            graphics.pose().popPose();
            if (!chosen || jet == null) {
                continue;
            }
            int cx = (int) Math.round(point.x), cy = (int) Math.round(point.y), line = minecraft.font.lineHeight;
            graphics.drawCenteredString(minecraft.font, trackName(c), cx, cy - reach - line - 1, color);
            graphics.drawString(minecraft.font, distance(jet.getPosition(partialTick).distanceTo(at)), cx + reach + 3, cy - line, color);
            Integer speed = speeds.get(c.id());
            if (speed != null) {
                graphics.drawString(minecraft.font, Math.round(speed / 3.6F) + " m/s", cx + reach + 3, cy + 1, color);
            }
            graphics.drawCenteredString(minecraft.font, "ALT " + Math.round(at.y) + " m", cx, cy + reach + 14, color); // under SBW's [X] hint
        }
    }
}
