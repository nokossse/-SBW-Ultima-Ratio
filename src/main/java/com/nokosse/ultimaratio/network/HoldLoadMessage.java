package com.nokosse.ultimaratio.network;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.nokosse.ultimaratio.inventory.HoldMenu;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import com.nokosse.ultimaratio.UltimaRatio;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** LOAD in a carrier menu: winch a nearby vehicle into the hold of the carrier whose menu the player has open. */
public class HoldLoadMessage implements CustomPacketPayload {
    public static final Type<HoldLoadMessage> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(UltimaRatio.MODID, "hold_load"));
    public static final StreamCodec<FriendlyByteBuf, HoldLoadMessage> CODEC = StreamCodec.of((buf, m) -> encode(m, buf), HoldLoadMessage::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private final int vehicleId;

    public HoldLoadMessage(int vehicleId) {
        this.vehicleId = vehicleId;
    }

    public static void encode(HoldLoadMessage message, FriendlyByteBuf buf) {
        buf.writeVarInt(message.vehicleId);
    }

    public static HoldLoadMessage decode(FriendlyByteBuf buf) {
        return new HoldLoadMessage(buf.readVarInt());
    }

    public static void handle(HoldLoadMessage message, IPayloadContext ctx) {
        ServerPlayer player = ctx.player() instanceof ServerPlayer sp ? sp : null;
        // the hold re-checks range, size and ramp itself: the client's list is only a hint
        if (player != null && player.containerMenu instanceof HoldMenu menu && menu.carrier() != null
                && player.containerMenu.stillValid(player) && player.level().getEntity(message.vehicleId) instanceof VehicleEntity v) {
            menu.carrier().hold.loadNearby(v, player);
        }
    }
}
