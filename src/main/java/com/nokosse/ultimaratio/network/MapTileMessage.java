package com.nokosse.ultimaratio.network;

import com.nokosse.ultimaratio.client.TopoMapClient;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** One region of the cockpit map: 256 x 256 samples (2 blocks each), height and MapScanner class. */
public record MapTileMessage(int rx, int rz, byte[] heights, byte[] classes) {
    public static void encode(MapTileMessage message, FriendlyByteBuf buf) {
        buf.writeVarInt(message.rx);
        buf.writeVarInt(message.rz);
        buf.writeByteArray(message.heights);
        buf.writeByteArray(message.classes);
    }

    public static MapTileMessage decode(FriendlyByteBuf buf) {
        return new MapTileMessage(buf.readVarInt(), buf.readVarInt(), buf.readByteArray(65536), buf.readByteArray(65536));
    }

    public static void handle(MapTileMessage message, Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> TopoMapClient.accept(message)));
        ctx.setPacketHandled(true);
    }
}
