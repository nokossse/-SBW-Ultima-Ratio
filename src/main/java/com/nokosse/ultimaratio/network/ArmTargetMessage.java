package com.nokosse.ultimaratio.network;

import com.nokosse.ultimaratio.entity.Rwr;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import com.nokosse.ultimaratio.UltimaRatio;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** The ground emitter the player aims their next anti-radiation missile at (sourceId; empty: none). */
public record ArmTargetMessage(String source) implements CustomPacketPayload {
    public static final Type<ArmTargetMessage> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(UltimaRatio.MODID, "arm_target"));
    public static final StreamCodec<FriendlyByteBuf, ArmTargetMessage> CODEC = StreamCodec.of((buf, m) -> encode(m, buf), ArmTargetMessage::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(ArmTargetMessage message, FriendlyByteBuf buf) {
        buf.writeUtf(message.source, 64);
    }

    public static ArmTargetMessage decode(FriendlyByteBuf buf) {
        return new ArmTargetMessage(buf.readUtf(64));
    }

    public static void handle(ArmTargetMessage message, IPayloadContext ctx) {
        if (ctx.player() instanceof ServerPlayer player) {
            Rwr.chooseArmTarget(player, message.source);
        }
    }
}
