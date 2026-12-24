package com.nokosse.ultimaratio.client;

import com.nokosse.ultimaratio.entity.RafaleEntity;
import com.nokosse.ultimaratio.init.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/** The jamming pod as heard in the cockpit: switch-on, ready, running loop, shutdown. */
public final class JammerSounds {
    private static RafaleEntity jet;
    private static byte last;

    private JammerSounds() {
    }

    public static void tick(RafaleEntity entity) {
        var player = Minecraft.getInstance().player;
        if (player == null || player.getVehicle() != entity) {
            if (jet == entity) {
                jet = null;
            }
            return;
        }
        byte state = entity.jamState();
        boolean boarded = jet != entity;
        if (!boarded && state == last) {
            return;
        }
        if (!boarded) {
            if (state == RafaleEntity.JAM_WARMING) {
                play(ModSounds.RADAR_SWITCH.get());
            } else if (state == RafaleEntity.JAM_ON) {
                play(ModSounds.JAMMER_READY.get());
            } else if (last > RafaleEntity.JAM_OFF) {
                play(ModSounds.JAMMER_OFF.get());
            }
        }
        if (state == RafaleEntity.JAM_ON) {
            Minecraft.getInstance().getSoundManager().play(new Loop(entity));
        }
        jet = entity;
        last = state;
    }

    private static void play(SoundEvent sound) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, 1F));
    }

    private static final class Loop extends AbstractTickableSoundInstance {
        private final RafaleEntity entity;

        private Loop(RafaleEntity entity) {
            super(ModSounds.JAMMER_LOOP.get(), SoundSource.MASTER, SoundInstance.createUnseededRandom());
            this.entity = entity;
            this.looping = true;
            this.delay = 0;
            this.relative = true;
            this.attenuation = Attenuation.NONE;
        }

        @Override
        public void tick() {
            var player = Minecraft.getInstance().player;
            if (this.entity.isRemoved() || this.entity.jamState() != RafaleEntity.JAM_ON
                    || player == null || player.getVehicle() != this.entity) {
                this.stop();
            }
        }
    }
}
