package com.nokosse.ultimaratio.network;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import com.nokosse.ultimaratio.block.entity.Gf300BlockEntity;
import com.nokosse.ultimaratio.inventory.Gf300Menu;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import com.nokosse.ultimaratio.UltimaRatio;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** The on/off button under a GF300, GM400 or Giraffe 1X screen, from a player who has that screen open. */
public record RadarBlockToggleMessage(BlockPos pos) implements CustomPacketPayload {
    public static final Type<RadarBlockToggleMessage> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(UltimaRatio.MODID, "radar_block_toggle"));
    public static final StreamCodec<FriendlyByteBuf, RadarBlockToggleMessage> CODEC = StreamCodec.of((buf, m) -> encode(m, buf), RadarBlockToggleMessage::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(RadarBlockToggleMessage message, FriendlyByteBuf buf) {
        buf.writeBlockPos(message.pos);
    }

    public static RadarBlockToggleMessage decode(FriendlyByteBuf buf) {
        return new RadarBlockToggleMessage(buf.readBlockPos());
    }

    public static void handle(RadarBlockToggleMessage message, IPayloadContext ctx) {
        ServerPlayer player = ctx.player() instanceof ServerPlayer sp ? sp : null;
        if (player != null && player.containerMenu instanceof Gf300Menu menu && menu.isFor(message.pos)
                && player.level().getBlockEntity(message.pos) instanceof Gf300BlockEntity radar) {
            radar.toggle();
            if (radar.isEnabled() && !radar.hasSky()) {
                player.displayClientMessage(Component.translatable("tips.ultimaratio.radar.no_sky")
                        .withStyle(ChatFormatting.RED), true);
            }
        }
    }
}
