package com.nokosse.ultimaratio.network;

import com.nokosse.ultimaratio.entity.A400mEntity;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import com.nokosse.ultimaratio.UltimaRatio;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Cargo ramp key, sent by the A400M pilot or co-pilot. */
public class A400mRampMessage implements CustomPacketPayload {
    public static final Type<A400mRampMessage> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(UltimaRatio.MODID, "a400m_ramp"));
    public static final StreamCodec<FriendlyByteBuf, A400mRampMessage> CODEC = StreamCodec.of((buf, m) -> encode(m, buf), A400mRampMessage::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(A400mRampMessage message, FriendlyByteBuf buf) {
    }

    public static A400mRampMessage decode(FriendlyByteBuf buf) {
        return new A400mRampMessage();
    }

    public static void handle(A400mRampMessage message, IPayloadContext ctx) {
        ServerPlayer player = ctx.player() instanceof ServerPlayer sp ? sp : null;
        if (player != null && player.getVehicle() instanceof A400mEntity a400m
                && a400m.getSeatIndex(player) < A400mEntity.RAMP_SEATS) {
            a400m.toggleRamp();
        }
    }
}
