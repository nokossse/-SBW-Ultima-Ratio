package com.nokosse.ultimaratio.client;

import com.nokosse.ultimaratio.UltimaRatio;
import com.nokosse.ultimaratio.init.ModBlocks;
import net.minecraft.world.item.DyeableLeatherItem;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** The leather tint of the G-suit's icon: vanilla only registers it for its own armour. */
@Mod.EventBusSubscriber(modid = UltimaRatio.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public class GSuitColor {
    @SubscribeEvent
    public static void onItemColors(RegisterColorHandlersEvent.Item event) {
        event.register((stack, layer) -> layer == 0 ? ((DyeableLeatherItem) stack.getItem()).getColor(stack) : -1,
                ModBlocks.G_SUIT.get());
    }
}
