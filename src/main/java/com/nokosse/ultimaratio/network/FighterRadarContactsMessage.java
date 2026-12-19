package com.nokosse.ultimaratio.network;

import com.nokosse.ultimaratio.client.FighterRadarClient;
import com.nokosse.ultimaratio.entity.FighterRadar;
import net.minecraft.network.FriendlyByteBuf;
import com.nokosse.ultimaratio.UltimaRatio;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/** The tracks a radar holds (fighter, radar vehicle, radar block), for the screen of whoever works it. */
public record FighterRadarContactsMessage(List<FighterRadar.Contact> contacts) implements CustomPacketPayload {
    public static final Type<FighterRadarContactsMessage> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(UltimaRatio.MODID, "fighter_radar_contacts"));
    public static final StreamCodec<FriendlyByteBuf, FighterRadarContactsMessage> CODEC = StreamCodec.of((buf, m) -> encode(m, buf), FighterRadarContactsMessage::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(FighterRadarContactsMessage message, FriendlyByteBuf buf) {
        buf.writeCollection(message.contacts, (b, c) -> {
            b.writeVarInt(c.id());
            b.writeByte(c.kind());
            b.writeFloat(c.x());
            b.writeFloat(c.y());
            b.writeFloat(c.z());
            b.writeVarInt(c.type());
        });
    }

    public static FighterRadarContactsMessage decode(FriendlyByteBuf buf) {
        return new FighterRadarContactsMessage(buf.readList(b ->
                new FighterRadar.Contact(b.readVarInt(), b.readByte(), b.readFloat(), b.readFloat(), b.readFloat(), 0, b.readVarInt())));
    }

    public static void handle(FighterRadarContactsMessage message, IPayloadContext ctx) {
        FighterRadarClient.setContacts(message.contacts);
    }
}
