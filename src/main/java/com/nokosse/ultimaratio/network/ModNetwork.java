package com.nokosse.ultimaratio.network;

import com.nokosse.ultimaratio.UltimaRatio;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

@EventBusSubscriber(modid = UltimaRatio.MODID)
public final class ModNetwork {
    private ModNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        // bump whenever a message's format changes: a client and server out of step then refuse to connect instead of misreading
        PayloadRegistrar r = event.registrar("2");
        r.playToServer(ArmTargetMessage.TYPE, ArmTargetMessage.CODEC, ArmTargetMessage::handle);
        r.playToServer(VbmrDecoyMessage.TYPE, VbmrDecoyMessage.CODEC, VbmrDecoyMessage::handle);
        r.playToServer(VsrReleaseMessage.TYPE, VsrReleaseMessage.CODEC, VsrReleaseMessage::handle);
        r.playToServer(VsrMarkMessage.TYPE, VsrMarkMessage.CODEC, VsrMarkMessage::handle);
        r.playToServer(DroneSelectMessage.TYPE, DroneSelectMessage.CODEC, DroneSelectMessage::handle);
        r.playToClient(GcsListMessage.TYPE, GcsListMessage.CODEC, GcsListMessage::handle);
        r.playToServer(GcsSelectMessage.TYPE, GcsSelectMessage.CODEC, GcsSelectMessage::handle);
        r.playToServer(GcsRefreshMessage.TYPE, GcsRefreshMessage.CODEC, GcsRefreshMessage::handle);
        r.playToClient(GcsPilotMessage.TYPE, GcsPilotMessage.CODEC, GcsPilotMessage::handle);
        r.playToServer(ReaperAimMessage.TYPE, ReaperAimMessage.CODEC, ReaperAimMessage::handle);
        r.playToServer(A400mRampMessage.TYPE, A400mRampMessage.CODEC, A400mRampMessage::handle);
        r.playToServer(HoldLoadMessage.TYPE, HoldLoadMessage.CODEC, HoldLoadMessage::handle);
        r.playToServer(FighterRadarToggleMessage.TYPE, FighterRadarToggleMessage.CODEC, FighterRadarToggleMessage::handle);
        r.playToClient(FighterRadarContactsMessage.TYPE, FighterRadarContactsMessage.CODEC, FighterRadarContactsMessage::handle);
        r.playToServer(RadarBlockToggleMessage.TYPE, RadarBlockToggleMessage.CODEC, RadarBlockToggleMessage::handle);
        r.playToServer(RadarLockMessage.TYPE, RadarLockMessage.CODEC, RadarLockMessage::handle);
        r.playToClient(RwrMessage.TYPE, RwrMessage.CODEC, RwrMessage::handle);
    }
}
