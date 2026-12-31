package com.nokosse.ultimaratio.network;

import com.nokosse.ultimaratio.event.MapScanner;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** The cockpit map asks for one 512 x 512 block region (region file coordinates). */
public record MapRequestMessage(int rx, int rz) {
    public static void encode(MapRequestMessage message, FriendlyByteBuf buf) {
        buf.writeVarInt(message.rx);
        buf.writeVarInt(message.rz);
    }

    public static MapRequestMessage decode(FriendlyByteBuf buf) {
        return new MapRequestMessage(buf.readVarInt(), buf.readVarInt());
    }

    public static void handle(MapRequestMessage message, Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        ctx.enqueueWork(() -> {
            if (ctx.getSender() != null) {
                MapScanner.request(ctx.getSender(), message.rx, message.rz);
            }
        });
        ctx.setPacketHandled(true);
    }
}
