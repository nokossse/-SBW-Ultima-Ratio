package com.nokosse.ultimaratio.client;

import com.atsuishio.superbwarfare.data.gun.GunProp;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.event.ClickEventHandler;
import com.atsuishio.superbwarfare.event.ClientEventHandler;
import com.atsuishio.superbwarfare.init.ModKeyMappings;
import com.mojang.blaze3d.platform.InputConstants;
import com.nokosse.ultimaratio.UltimaRatio;
import com.nokosse.ultimaratio.init.ModEntities;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector4d;
import org.lwjgl.glfw.GLFW;

/**
 * Aiming bombs from the Gripen's cockpit: holding the aim button, the view travels down until the map display is in the
 * middle of the screen. The drop key (Q) switches between that and SBW's own bomb sight from the pod.
 * <p>
 * SBW must not know it is zooming while the map is looked at (it would move the camera and draw its sight), so
 * ClientEventHandler.zoomVehicle is held false and the button is read here.
 */
@Mod.EventBusSubscriber(modid = UltimaRatio.MODID, value = Dist.CLIENT)
public final class BombMapView {
    /** Centre of move_map_display in the vehicle's frame (jas39e.geo.json, its parents tab2 and commands applied). */
    private static final double SCREEN_Y = 2.545, SCREEN_Z = 4.424;
    /** Field of view over the map: the display then fills about two thirds of the height. */
    private static final double FOV = 31;
    private static final float SECONDS = 0.35F;

    /** Aiming through the pod for this press; the next one starts on the map again. */
    private static boolean pod;
    private static boolean onMap;
    private static float travel;
    private static long frame;

    private BombMapView() {
    }

    /** The Gripen flown from its cockpit with a bomb selected, or null. */
    private static VehicleEntity bomber() {
        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        if (player == null || !(player.getVehicle() instanceof VehicleEntity jet) || jet.getType() != ModEntities.JAS39E.get()
                || jet.getFirstPassenger() != player || !minecraft.options.getCameraType().isFirstPerson()) {
            return null;
        }
        var gun = jet.getGunData(player);
        return gun != null && "@AirBomb".equals(gun.get(GunProp.CROSSHAIR)) ? jet : null;
    }

    /** SBW cancels the mouse event in a cockpit, so its key mapping never reads as down: ask the window. */
    private static boolean aiming() {
        var minecraft = Minecraft.getInstance();
        if (minecraft.screen != null) {
            return false;
        }
        var key = ModKeyMappings.HOLD_ZOOM.getKey();
        long window = minecraft.getWindow().getWindow();
        boolean held = key.getType() == InputConstants.Type.MOUSE
                ? GLFW.glfwGetMouseButton(window, key.getValue()) == GLFW.GLFW_PRESS
                : key.getValue() >= 0 && InputConstants.isKeyDown(window, key.getValue());
        return held || ClickEventHandler.switchZoom;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || bomber() == null) {
            return;
        }
        // never drops the held item from the cockpit, aiming or not
        var drop = Minecraft.getInstance().options.keyDrop;
        while (drop.consumeClick()) {
            if (aiming()) {
                pod = !pod;
            }
        }
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        boolean aim = aiming();
        if (!aim) {
            pod = false;
        }
        boolean was = onMap;
        onMap = aim && !pod && bomber() != null;
        if (onMap) {
            ClientEventHandler.zoomVehicle = false;
        } else if (was && aim) {
            // back to SBW's sight with the button still held
            ClientEventHandler.zoomVehicle = true;
        }
        long now = System.nanoTime();
        float step = Math.min(0.1F, (now - frame) / 1e9F) / SECONDS;
        frame = now;
        // to the pod at once (another camera altogether), back to the cockpit's view with the same travel
        travel = pod || bomber() == null ? 0F : Mth.clamp(travel + (onMap ? step : -step), 0F, 1F);
    }

    private static float eased() {
        return travel * travel * (3 - 2 * travel);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        VehicleEntity jet = travel > 0 ? bomber() : null;
        if (jet == null) {
            return;
        }
        Vector4d screen = jet.getVehicleTransform((float) event.getPartialTick()).transform(new Vector4d(0, SCREEN_Y, SCREEN_Z, 1));
        Vec3 to = new Vec3(screen.x, screen.y, screen.z).subtract(event.getCamera().getPosition());
        float yaw = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90F;
        float pitch = (float) (-Mth.atan2(to.y, to.horizontalDistance()) * Mth.RAD_TO_DEG);
        event.setYaw(Mth.rotLerp(eased(), event.getYaw(), yaw));
        event.setPitch(Mth.lerp(eased(), event.getPitch(), pitch));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onFov(ViewportEvent.ComputeFov event) {
        if (travel > 0 && event.usedConfiguredFov()) {
            event.setFOV(Mth.lerp(eased(), event.getFOV(), FOV));
        }
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.options.hideGui || bomber() == null || !aiming()) {
            return;
        }
        Component hint = Component.translatable(pod ? "hud.ultimaratio.bomb.map" : "hud.ultimaratio.bomb.pod",
                minecraft.options.keyDrop.getTranslatedKeyMessage());
        event.getGuiGraphics().drawCenteredString(minecraft.font, hint, event.getWindow().getGuiScaledWidth() / 2,
                event.getWindow().getGuiScaledHeight() - 62, 0xFFFFFFFF);
    }
}
