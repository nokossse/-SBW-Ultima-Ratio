package com.nokosse.ultimaratio.network;

import com.nokosse.ultimaratio.client.RwrClient;
import com.nokosse.ultimaratio.entity.Rwr;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.ComponentSerialization;
import com.nokosse.ultimaratio.UltimaRatio;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;

/**
 * The radars lighting up the aircraft this player rides (Rwr), for its RWR scope and beep, and the ground radars
 * transmitting within reach, the only ones an anti-radiation missile can be aimed at.
 */
public record RwrMessage(List<Rwr.Emitter> emitters, List<Rwr.Ground> grounds) implements CustomPacketPayload {
    public static final Type<RwrMessage> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(UltimaRatio.MODID, "rwr"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RwrMessage> CODEC = StreamCodec.of((buf, m) -> encode(m, buf), RwrMessage::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(RwrMessage message, RegistryFriendlyByteBuf buf) {
        buf.writeCollection(message.emitters, (b, e) -> {
            b.writeInt(e.key());
            b.writeByte(e.kind());
            b.writeFloat(e.x());
            b.writeFloat(e.z());
        });
        buf.writeCollection(message.grounds, (b, g) -> {
            b.writeUtf(g.source());
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, g.name());
            b.writeFloat(g.x());
            b.writeFloat(g.y());
            b.writeFloat(g.z());
        });
    }

    public static RwrMessage decode(RegistryFriendlyByteBuf buf) {
        return new RwrMessage(buf.readList(b -> new Rwr.Emitter(b.readInt(), b.readByte(), b.readFloat(), b.readFloat())),
                buf.readList(b -> new Rwr.Ground(b.readUtf(), ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf), b.readFloat(), b.readFloat(), b.readFloat())));
    }

    public static void handle(RwrMessage message, IPayloadContext ctx) {
        RwrClient.setEmitters(message.emitters, message.grounds);
    }
}
