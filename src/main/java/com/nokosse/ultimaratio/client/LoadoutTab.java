package com.nokosse.ultimaratio.client;

import com.atsuishio.superbwarfare.client.screens.AbstractVehicleContainerScreen;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.nokosse.ultimaratio.UltimaRatio;
import com.nokosse.ultimaratio.UltimaRatioConfig;
import com.nokosse.ultimaratio.client.screen.LoadoutScreen;
import com.nokosse.ultimaratio.entity.Loadout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** The "Inventaire" / "Armement" tabs above a jet's inventory. */
@Mod.EventBusSubscriber(modid = UltimaRatio.MODID, value = Dist.CLIENT)
public final class LoadoutTab {
    private LoadoutTab() {
    }

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Post event) {
        if (event.getScreen() instanceof AbstractVehicleContainerScreen<?> screen) {
            VehicleEntity vehicle = screen.getMenu().getVehicle();
            if (vehicle != null && UltimaRatioConfig.ENABLE_LOADOUT.get() && !Loadout.stations(vehicle).isEmpty()) {
                int x = screen.getGuiLeft();
                int y = screen.getGuiTop() - Tab.HEIGHT;
                event.addListener(new Tab(x, y, "gui.ultimaratio.loadout.inventory", true, vehicle, () -> { }));
                event.addListener(new Tab(x + Tab.WIDTH, y, "gui.ultimaratio.loadout", false, vehicle,
                        () -> Minecraft.getInstance().setScreen(new LoadoutScreen(screen, vehicle))));
            }
        }
    }

    /** No HUD (hotbar, cockpit) under the loadout screen: its pylon bar sits where the hotbar is. */
    @SubscribeEvent
    public static void onHud(RenderGuiEvent.Pre event) {
        if (Minecraft.getInstance().screen instanceof LoadoutScreen) {
            event.setCanceled(true);
        }
    }

    /**
     * A folder tab standing on the panel below it: the selected one runs into the panel, the other stops at its edge. The
     * loadout one is greyed unless the jet is parked.
     */
    public static final class Tab extends Button {
        public static final int WIDTH = 62;
        public static final int HEIGHT = 16;
        /** How far the selected tab covers the panel's top border. */
        private static final int OVERLAP = 3;

        private final boolean selected;
        private final boolean needsParked;
        private final VehicleEntity vehicle;

        public Tab(int x, int y, String key, boolean selected, VehicleEntity vehicle, Runnable open) {
            super(x, y, WIDTH, HEIGHT, Component.translatable(key), button -> open.run(), DEFAULT_NARRATION);
            this.selected = selected;
            this.needsParked = !selected && key.equals("gui.ultimaratio.loadout");
            this.vehicle = vehicle;
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            this.active = !this.needsParked || Loadout.parked(this.vehicle);
            if (!this.selected) {
                var hint = Component.translatable("gui.ultimaratio.loadout.config");
                this.setTooltip(Tooltip.create(this.active ? hint
                        : Component.translatable("gui.ultimaratio.loadout.parked").append("\n").append(hint)));
            }
            int x = this.getX();
            int y = this.getY() + (this.selected ? 0 : 2);
            int right = x + this.width;
            int bottom = this.getY() + this.height + (this.selected ? OVERLAP : 0);
            int face = this.selected ? 0xFFC6C6C6 : this.active && this.isHovered() ? 0xFFB0B0B0 : 0xFF8B8B8B;
            // black outline with cut corners, then the face and its light / shadow edges
            graphics.fill(x + 2, y, right - 2, y + 1, 0xFF000000);
            graphics.fill(x, y + 2, x + 1, bottom, 0xFF000000);
            graphics.fill(right - 1, y + 2, right, bottom, 0xFF000000);
            graphics.fill(x + 1, y + 1, x + 2, y + 2, 0xFF000000);
            graphics.fill(right - 2, y + 1, right - 1, y + 2, 0xFF000000);
            graphics.fill(x + 1, y + 2, right - 1, bottom, face);
            graphics.fill(x + 2, y + 1, right - 2, y + 2, face);
            graphics.fill(x + 2, y + 1, right - 3, y + 3, 0xFFFFFFFF);
            graphics.fill(x + 1, y + 2, x + 3, bottom, 0xFFFFFFFF);
            graphics.fill(right - 3, y + 3, right - 1, bottom, 0xFF555555);
            var font = Minecraft.getInstance().font;
            graphics.drawString(font, this.getMessage(), x + (this.width - font.width(this.getMessage())) / 2,
                    this.getY() + 5, this.active ? 0x404040 : 0x606060, false);
        }
    }
}
