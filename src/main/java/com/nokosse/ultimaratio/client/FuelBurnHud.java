package com.nokosse.ultimaratio.client;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.nokosse.ultimaratio.UltimaRatio;
import com.nokosse.ultimaratio.entity.Loadout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Locale;

/** Fuel burn multiplier of a jet with pylons, right of SBW's speed readout. Drops as stores leave the pylons. */
@Mod.EventBusSubscriber(modid = UltimaRatio.MODID, value = Dist.CLIENT)
public class FuelBurnHud {
    private static final ResourceLocation SBW_VEHICLE_HUD = new ResourceLocation("superbwarfare", "superbwarfare_vehicle_hud");

    @SubscribeEvent
    public static void onOverlay(RenderGuiOverlayEvent.Post event) {
        if (!SBW_VEHICLE_HUD.equals(event.getOverlay().id())) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || player.isSpectator() || !(player.getVehicle() instanceof VehicleEntity vehicle)
                || vehicle.getFirstPassenger() != player || Loadout.stations(vehicle).isEmpty()) {
            return;
        }
        // SBW lifts its readouts when the armor plate bar is shown
        var chest = player.getItemBySlot(EquipmentSlot.CHEST);
        int lift = chest.getTag() != null && chest.getTag().contains("ArmorPlate") ? 9 : 0;
        // same factor as RafaleEntity's burn; x = right of SBW's speed text at 85, up to 4 digits
        event.getGuiGraphics().drawString(mc.font, String.format(Locale.ROOT, "FUEL x%.2f", 1 + Loadout.load(vehicle)),
                150, event.getWindow().getGuiScaledHeight() - 22 - lift, -1, false);
    }
}
