package com.nokosse.ultimaratio.network;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.inventory.menu.AbstractVehicleContainerMenu;
import com.nokosse.ultimaratio.UltimaRatioConfig;
import com.nokosse.ultimaratio.entity.Loadout;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Client -> server: put a store ("" = nothing) on a pylon pair of the vehicle whose inventory the sender has open. */
public record LoadoutMessage(int station, String store) {
    public static void encode(LoadoutMessage msg, FriendlyByteBuf buf) {
        buf.writeVarInt(msg.station);
        buf.writeUtf(msg.store, 32);
    }

    public static LoadoutMessage decode(FriendlyByteBuf buf) {
        return new LoadoutMessage(buf.readVarInt(), buf.readUtf(32));
    }

    public static void handle(LoadoutMessage msg, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> {
            ServerPlayer player = context.get().getSender();
            // The open menu is the permission: SBW only keeps it while the sender is in reach of the vehicle.
            if (player != null && player.containerMenu instanceof AbstractVehicleContainerMenu menu && menu.stillValid(player)) {
                VehicleEntity vehicle = menu.getVehicle();
                if (vehicle != null && UltimaRatioConfig.ENABLE_LOADOUT.get() && Loadout.parked(vehicle)) {
                    Loadout.apply(vehicle, msg.station, msg.store.isEmpty() ? null : msg.store);
                }
            }
        });
        context.get().setPacketHandled(true);
    }
}
