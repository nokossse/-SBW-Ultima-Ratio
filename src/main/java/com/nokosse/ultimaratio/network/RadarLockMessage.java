package com.nokosse.ultimaratio.network;

import com.atsuishio.superbwarfare.inventory.menu.AbstractVehicleContainerMenu;
import com.nokosse.ultimaratio.block.entity.Gf300BlockEntity;
import com.nokosse.ultimaratio.entity.RadarVehicleEntity;
import com.nokosse.ultimaratio.inventory.Gf300Menu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import com.nokosse.ultimaratio.UltimaRatio;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * The lock button beside a ground radar's picture: {@code target} the entity to follow, -1 to turn again. The radar is
 * the one whose screen the player has open (block or truck), or the truck they ride.
 */
public record RadarLockMessage(int target) implements CustomPacketPayload {
    public static final Type<RadarLockMessage> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(UltimaRatio.MODID, "radar_lock"));
    public static final StreamCodec<FriendlyByteBuf, RadarLockMessage> CODEC = StreamCodec.of((buf, m) -> encode(m, buf), RadarLockMessage::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void encode(RadarLockMessage message, FriendlyByteBuf buf) {
        buf.writeVarInt(message.target);
    }

    public static RadarLockMessage decode(FriendlyByteBuf buf) {
        return new RadarLockMessage(buf.readVarInt());
    }

    public static void handle(RadarLockMessage message, IPayloadContext ctx) {
        ServerPlayer player = ctx.player() instanceof ServerPlayer sp ? sp : null;
        if (player == null) return;
        int target = Math.max(-1, message.target);
        if (player.containerMenu instanceof Gf300Menu menu) {
            if (menu.pos() != null && player.level().getBlockEntity(menu.pos()) instanceof Gf300BlockEntity radar) {
                radar.lock(target);
            }
        } else if (player.containerMenu instanceof AbstractVehicleContainerMenu menu
                && menu.getVehicle() instanceof RadarVehicleEntity truck) {
            truck.lock(target);
        } else if (player.getVehicle() instanceof RadarVehicleEntity truck) {
            truck.lock(target);
        }
    }
}
