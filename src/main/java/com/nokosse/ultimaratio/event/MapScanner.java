package com.nokosse.ultimaratio.event;

import com.mojang.serialization.Codec;
import com.nokosse.ultimaratio.UltimaRatio;
import com.nokosse.ultimaratio.entity.RafaleEntity;
import com.nokosse.ultimaratio.network.MapTileMessage;
import com.nokosse.ultimaratio.network.ModNetwork;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The server side of the Gripen's map: heights and ground types of one region at a time, from the chunks saved on disk
 * (never loading or generating any), so a finished map shows whole without being flown over. Loaded chunks are read live.
 */
@Mod.EventBusSubscriber(modid = UltimaRatio.MODID)
public final class MapScanner {
    public static final byte NONE = 0, WATER = 1, LAND = 2, FOREST = 3, BUILT = 4;
    private static final int CHUNKS = 32 * 32;
    /** Chunk reads in flight at once, and chunks handed out per tick. */
    private static final int IN_FLIGHT = 128, PER_TICK = 96;

    private static final Codec<PalettedContainer<BlockState>> STATES = PalettedContainer.codecRW(Block.BLOCK_STATE_REGISTRY,
            BlockState.CODEC, PalettedContainer.Strategy.SECTION_STATES, Blocks.AIR.defaultBlockState());
    private static final Set<MapColor> BUILT_COLORS = Set.of(MapColor.COLOR_GRAY, MapColor.COLOR_LIGHT_GRAY,
            MapColor.COLOR_BLACK, MapColor.METAL);

    private static final class Job {
        final ServerPlayer player;
        final ServerLevel level;
        final int rx, rz;
        final boolean onDisk;
        final byte[] heights = new byte[65536], classes = new byte[65536];
        final AtomicInteger pending = new AtomicInteger();
        int next;

        Job(ServerPlayer player, int rx, int rz) {
            this.player = player;
            this.level = player.serverLevel();
            this.rx = rx;
            this.rz = rz;
            // reading a region with no file would make the game create an empty one
            this.onDisk = Files.exists(DimensionType.getStorageFolder(this.level.dimension(),
                    this.level.getServer().getWorldPath(LevelResource.ROOT)).resolve("region/r." + rx + "." + rz + ".mca"));
        }
    }

    private static final List<Job> running = new ArrayList<>();
    private static final ArrayDeque<Job> waiting = new ArrayDeque<>();

    private MapScanner() {
    }

    public static void request(ServerPlayer player, int rx, int rz) {
        // only a jet's pilot, around the jet, a few at a time: the message costs disk reads
        if (!(player.getVehicle() instanceof RafaleEntity jet) || jet.getFirstPassenger() != player
                || Math.abs(rx - (player.getBlockX() >> 9)) > 8 || Math.abs(rz - (player.getBlockZ() >> 9)) > 8) {
            return;
        }
        int queued = 0;
        for (List<Job> jobs : List.of(running, List.copyOf(waiting))) {
            for (Job job : jobs) {
                if (job.player == player) {
                    if (job.rx == rx && job.rz == rz) {
                        return;
                    }
                    queued++;
                }
            }
        }
        if (queued < 8) {
            waiting.add(new Job(player, rx, rz));
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        while (running.size() < 2 && !waiting.isEmpty()) {
            running.add(waiting.poll());
        }
        int budget = PER_TICK;
        for (var it = running.iterator(); it.hasNext(); ) {
            Job job = it.next();
            if (job.player.hasDisconnected() || job.player.serverLevel() != job.level) {
                it.remove();
                continue;
            }
            while (job.next < CHUNKS && budget > 0 && job.pending.get() < IN_FLIGHT) {
                scan(job, job.next % 32, job.next / 32);
                job.next++;
                budget--;
            }
            if (job.next == CHUNKS && job.pending.get() == 0) {
                ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> job.player),
                        new MapTileMessage(job.rx, job.rz, job.heights, job.classes));
                it.remove();
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        running.clear();
        waiting.clear();
    }

    public interface Blocksource {
        BlockState at(int x, int y, int z);
    }

    private static void scan(Job job, int cx, int cz) {
        int x = job.rx * 32 + cx, z = job.rz * 32 + cz, minY = job.level.getMinBuildHeight();
        LevelChunk chunk = job.level.getChunkSource().getChunkNow(x, z);
        if (chunk != null) {
            sample(job.classes, job.heights, cx, cz, minY,
                    (bx, bz) -> chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz),
                    (bx, bz) -> chunk.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz),
                    (bx, by, bz) -> chunk.getBlockState(new BlockPos(x * 16 + bx, by, z * 16 + bz)));
            return;
        }
        if (!job.onDisk) {
            return;
        }
        int bits = Mth.ceillog2(job.level.getHeight() + 1);
        job.pending.incrementAndGet();
        job.level.getChunkSource().chunkMap.read(new ChunkPos(x, z)).thenAcceptAsync(
                        tag -> tag.ifPresent(t -> fromNbt(job, cx, cz, minY, bits, t)), Util.backgroundExecutor())
                .whenComplete((done, error) -> {
                    if (error != null) {
                        UltimaRatio.LOGGER.warn("Map: chunk {},{} unreadable", x, z, error);
                    }
                    job.pending.decrementAndGet();
                });
    }

    /** shortcut: chunks saved before 1.18 (other layout) show as unknown until the game loads them once. */
    private static void fromNbt(Job job, int cx, int cz, int minY, int bits, CompoundTag tag) {
        CompoundTag maps = tag.getCompound("Heightmaps");
        long[] ground = maps.getLongArray("MOTION_BLOCKING_NO_LEAVES"), surface = maps.getLongArray("WORLD_SURFACE");
        if (ground.length == 0 || surface.length == 0) {
            return;
        }
        SimpleBitStorage groundBits = new SimpleBitStorage(bits, 256, ground), surfaceBits = new SimpleBitStorage(bits, 256, surface);
        @SuppressWarnings("unchecked")
        PalettedContainer<BlockState>[] sections = new PalettedContainer[256];
        ListTag list = tag.getList("sections", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag section = list.getCompound(i);
            if (section.contains("block_states")) {
                sections[section.getByte("Y") + 128] = STATES.parse(NbtOps.INSTANCE, section.getCompound("block_states"))
                        .result().orElse(null);
            }
        }
        sample(job.classes, job.heights, cx, cz, minY,
                (bx, bz) -> minY + groundBits.get(bx + bz * 16) - 1,
                (bx, bz) -> minY + surfaceBits.get(bx + bz * 16) - 1,
                (bx, by, bz) -> {
                    var section = sections[(by >> 4) + 128];
                    return section == null ? Blocks.AIR.defaultBlockState() : section.get(bx, by & 15, bz);
                });
    }

    public interface Top {
        int at(int x, int z);
    }

    /** The chunk's 8 x 8 samples; a built block anywhere in a sample's 2 x 2 wins, so thin roads stay. */
    public static void sample(byte[] classes, byte[] heights, int cx, int cz, int minY, Top ground, Top surface,
                              Blocksource blocks) {
        for (int sz = 0; sz < 8; sz++) {
            for (int sx = 0; sx < 8; sx++) {
                int index = (cz * 8 + sz) * 256 + cx * 8 + sx;
                int y = ground.at(sx * 2, sz * 2);
                if (y < minY) {
                    continue;
                }
                byte kind = classify(blocks.at(sx * 2, y, sz * 2), blocks, sx * 2, surface.at(sx * 2, sz * 2), sz * 2, minY);
                for (int k = 1; k < 4 && kind != BUILT; k++) {
                    int bx = sx * 2 + (k & 1), bz = sz * 2 + (k >> 1), by = ground.at(bx, bz);
                    if (by >= minY && built(blocks.at(bx, by, bz))) {
                        kind = BUILT;
                    }
                }
                classes[index] = kind;
                heights[index] = (byte) Mth.clamp((y - minY) / 2, 0, 255);
            }
        }
    }

    private static byte classify(BlockState ground, Blocksource blocks, int x, int top, int z, int minY) {
        if (ground.getFluidState().is(FluidTags.WATER)) {
            return WATER;
        }
        if (top >= minY && blocks.at(x, top, z).is(BlockTags.LEAVES)) {
            return FOREST;
        }
        return built(ground) ? BUILT : LAND;
    }

    private static boolean built(BlockState state) {
        return state.is(Blocks.DIRT_PATH) || state.is(BlockTags.PLANKS) || state.is(BlockTags.STAIRS)
                || state.is(BlockTags.SLABS) || state.is(BlockTags.STONE_BRICKS)
                || BUILT_COLORS.contains(state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
    }
}
