package com.nokosse.ultimaratio.client;

import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import com.mojang.blaze3d.platform.InputConstants;
import com.nokosse.ultimaratio.UltimaRatio;
import com.nokosse.ultimaratio.entity.A400mEntity;
import com.nokosse.ultimaratio.network.A400mRampMessage;
import com.nokosse.ultimaratio.network.ModNetwork;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = UltimaRatio.MODID, value = Dist.CLIENT)
public class A400mClientEvents {
    /** Registered in ModEntityRenderers (mod bus). G: free in vanilla and SBW. */
    public static final KeyMapping CARGO_RAMP = new KeyMapping("key.ultimaratio.cargo_ramp",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, "key.categories.ultimaratio");

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        while (CARGO_RAMP.consumeClick()) {
            var player = Minecraft.getInstance().player;
            if (player != null && player.getVehicle() instanceof A400mEntity a400m
                    && a400m.getSeatIndex(player) < A400mEntity.RAMP_SEATS) {
                PacketDistributor.sendToServer(new A400mRampMessage());
            }
        }
    }
}
