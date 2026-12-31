package com.nokosse.ultimaratio.entity;

import com.atsuishio.superbwarfare.client.animation.AnimationPlayType;
import com.atsuishio.superbwarfare.client.animation.entity.VehicleAnimationContext;
import com.atsuishio.superbwarfare.client.animation.entity.VehicleAnimationInstance;
import com.atsuishio.superbwarfare.data.gun.GunData;
import com.atsuishio.superbwarfare.data.vehicle.DefaultVehicleData;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.tools.ServerSyncedEntityHandler;
import com.nokosse.ultimaratio.UltimaRatioConfig;
import com.nokosse.ultimaratio.init.ModBlocks;
import com.nokosse.ultimaratio.item.JammingPodItem;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;

import java.util.LinkedHashMap;
import java.util.UUID;

/** Rafale C: SBW aircraft flight model (like the A-10), only the landing gear clips are ours. */
public class RafaleEntity extends VehicleEntity {
    /** Clip names of the landing gear, in the model's animation file; the F-35A has its own. */
    protected String gearUpAnim() {
        return "animation.rafale.gear_up";
    }

    protected String gearDownAnim() {
        return "animation.rafale.gear_down";
    }

    /** EW jamming pod: none aboard or no pylon for it, off, warming up, jamming. */
    public static final byte JAM_NONE = 0, JAM_OFF = 1, JAM_WARMING = 2, JAM_ON = 3;
    private static final EntityDataAccessor<Byte> JAM =
            SynchedEntityData.defineId(RafaleEntity.class, EntityDataSerializers.BYTE);
    private static final String JAM_WEAPON = "JAM";
    private static final EntityDataAccessor<Float> G =
            SynchedEntityData.defineId(RafaleEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> G_DOSE =
            SynchedEntityData.defineId(RafaleEntity.class, EntityDataSerializers.FLOAT);
    /** Server only. */
    private GLoad gLoad = new GLoad();
    private Vec3 lastNose;
    /** Server only, not saved: a reload switches the pod off. */
    private int jamWarmup;
    private int jamToggledAt;
    private boolean registeringRadarEntry;
    /** Client-only: game time the pod started warming up, for the HUD's percentage. */
    public long jamWarmStart;

    /** Client-only: the Eurofighter's dorsal air brake is out (clips air_brake_up / air_brake_down). */
    private boolean airBrakeOut;

    /** Client-only turbine spin angle in degrees; spins faster the faster the jet flies. */
    public float reactorSpin;
    public float reactorSpinO;
    public static final double DRY_MAX_KMH = 270;
    /** The violet cone starts to show here and reaches its first full size at DRY_MAX_KMH. */
    public static final double FADE_IN_KMH = 200;

    /** Client-only reheat stage 0..1 (0.2-0.55 partial from speed, 1 = full boost), smoothed from synced data. */
    public float afterburner;
    public float afterburnerO;
    /** Client-only, 0..2: nozzle petals opening at full reheat (yellow flame): 0..1 inner ring, then 1..2 outer ring, 1 s each. */
    public float nozzleOpen;
    public float nozzleOpenO;
    /** Client-only, for the loadout screen's copy: draw every store whatever the ammo, and light up these pylon pairs. */
    public boolean loadoutPreview;
    public int highlight = -1;
    public int selected = -1;
    /** Where the preview's pylons were last drawn, in GUI pixels: [station][side] = {x1, y1, x2, y2} of the pylon's axis. */
    public float[][][] pylonsOnScreen;

    /** Client-only: gear was mid-travel last tick, to play the start/loop/end sounds. */
    private boolean gearWasMoving;

    /** Client-only, 0..1: cockpit shake while the pilot holds Ctrl (afterburner) in first person. */
    public float shake;

    /** Client-only, 0..1: how far the 3pp idle loop has replaced the outside one (fades over 1 s). */
    public float idle3pFade;

    /** Gauge value under which the engine is considered stopped (about one pixel of the power ruler). */
    private static final float ENGINE_OFF_POWER = 0.01F;
    private static final int JAM_WARMUP = 200;

    /** Client-only: last tick's engine state, to start the cockpit sound when it lights. */
    private boolean cockpitSoundRunning;

    public RafaleEntity(EntityType<? extends RafaleEntity> type, Level level) {
        super(type, level);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(JAM, JAM_NONE);
        this.entityData.define(G, 1F);
        this.entityData.define(G_DOSE, 0F);
    }

    /** The pilot's positive G load. */
    public float gForce() {
        return this.entityData.get(G);
    }

    /** 0 clear .. 1 G-LOC, see {@link GLoad}. */
    public float gDose() {
        return this.entityData.get(G_DOSE);
    }

    private void tickGForce() {
        Vec3 nose = this.getViewVector(1F);
        if (!(this.getFirstPassenger() instanceof LivingEntity pilot)) {
            this.gLoad = new GLoad();
        } else {
            boolean wasOut = this.gLoad.knockedOut();
            double pull = this.lastNose == null || this.onGround() ? 0
                    : nose.subtract(this.lastNose).dot(this.getUpVec(1F).normalize());
            this.gLoad.tick(pull, this.getDeltaMovement().length() * 20,
                    pilot.getItemBySlot(EquipmentSlot.LEGS).is(ModBlocks.G_SUIT.get()));
            // off: the HUD still reads the G, nothing else happens to the pilot
            if (!UltimaRatioConfig.GFORCE.get()) {
                this.gLoad.clear();
            }
            if (this.gLoad.knockedOut() && !wasOut) {
                super.processInput((short) 0);
                super.mouseInput(0, 0);
            }
        }
        this.lastNose = nose;
        this.entityData.set(G, this.gLoad.g());
        this.entityData.set(G_DOSE, this.gLoad.dose());
    }

    /** G-LOC: the stick, the keys and the triggers answer nothing until the pilot comes round. */
    @Override
    public void processInput(short keys) {
        super.processInput(this.gLoad.knockedOut() ? 0 : keys);
    }

    @Override
    public void mouseInput(double x, double y) {
        boolean out = this.gLoad.knockedOut();
        super.mouseInput(out ? 0 : x, out ? 0 : y);
    }

    public byte jamState() {
        return this.entityData.get(JAM);
    }

    /** Invisible to enemy and neutral radars right now. */
    protected boolean stealthy() {
        return this.jamState() == JAM_ON;
    }

    /**
     * SBW uses TrackDistanceMultiply both for radars (tactical map included) and for seeker locks; only radars must lose
     * a stealthy jet, so it is 0 only while the radar entry is being registered (see baseTick) and untouched otherwise.
     */
    @Override
    public DefaultVehicleData computed() {
        DefaultVehicleData data = super.computed();
        data.trackDistanceMultiply = this.registeringRadarEntry ? 0.0 : 1.0;
        return data;
    }

    /** The first pod with charge left in the jet's inventory, else any pod, else empty. */
    private ItemStack jammingPod() {
        var inventory = this.getCapability(ForgeCapabilities.ITEM_HANDLER).orElse(null);
        ItemStack flat = ItemStack.EMPTY;
        for (int i = 0; inventory != null && i < inventory.getSlots(); i++) {
            ItemStack stack = inventory.getStackInSlot(i);
            if (stack.getItem() instanceof JammingPodItem) {
                if (JammingPodItem.energy(stack) > 0) {
                    return stack;
                }
                flat = stack;
            }
        }
        return flat;
    }

    /** Server: warm-up, battery drain, and the charge shown as the weapon's ammo. */
    private void tickJammer() {
        GunData gun = this.getGunData(JAM_WEAPON);
        ItemStack pod = gun == null ? ItemStack.EMPTY : this.jammingPod();
        byte state = this.jamState();
        boolean infinite = this.hasCreativeAmmoBoxCached();
        if (pod.isEmpty() || this.isWreck()) {
            state = JAM_NONE;
        } else {
            if (state == JAM_NONE) {
                state = JAM_OFF;
            } else if (state == JAM_WARMING && --this.jamWarmup <= 0) {
                state = JAM_ON;
            } else if (state == JAM_ON && !infinite) {
                // Typhoon's built-in jammer: 60 s per pod; the Gripen's pylon pod: 2 min
                JammingPodItem.drain(pod, this.getType() == com.nokosse.ultimaratio.init.ModEntities.EUROFIGHTER.get() ? 1200 : 2400);
            }
            if (!infinite && JammingPodItem.energy(pod) <= 0) {
                state = JAM_OFF;
            }
        }
        this.entityData.set(JAM, state);
        int percent = pod.isEmpty() ? 0 : infinite ? 100 : Mth.ceil(100F * JammingPodItem.energy(pod) / JammingPodItem.CAPACITY);
        if (gun != null && gun.ammo.get() != percent) {
            this.modifyGunData(JAM_WEAPON, data -> data.ammo.set(percent));
        }
    }

    /** Firing the JAM weapon switches the pod on (same warm-up as the radar) or off. */
    private void toggleJammer() {
        if (this.level().isClientSide || this.jamState() == JAM_NONE || this.tickCount - this.jamToggledAt < 10) {
            return;
        }
        this.jamToggledAt = this.tickCount;
        if (this.jamState() == JAM_OFF) {
            ItemStack pod = this.jammingPod();
            if (!pod.isEmpty() && (this.hasCreativeAmmoBoxCached() || JammingPodItem.energy(pod) > 0)) {
                this.jamWarmup = JAM_WARMUP;
                this.entityData.set(JAM, JAM_WARMING);
            }
        } else {
            this.entityData.set(JAM, JAM_OFF);
        }
    }

    @Override
    public void vehicleShoot(LivingEntity living, UUID uuid, Vec3 target) {
        if (this.gLoad.knockedOut()) {
            return;
        }
        GunData jam = this.getGunData(JAM_WEAPON);
        if (jam != null && this.getGunData(living) == jam) {
            this.toggleJammer();
            return;
        }
        super.vehicleShoot(living, uuid, target);
    }

    @Override
    public void vehicleShoot(LivingEntity living, String weapon, UUID uuid, Vec3 target) {
        if (this.gLoad.knockedOut()) {
            return;
        }
        if (JAM_WEAPON.equals(weapon)) {
            this.toggleJammer();
            return;
        }
        super.vehicleShoot(living, weapon, uuid, target);
    }

    @Override
    public Component firstPersonAmmoComponent(GunData data, Player player) {
        return data == this.getGunData(JAM_WEAPON) ? this.jamLabel(data) : super.firstPersonAmmoComponent(data, player);
    }

    @Override
    public Component thirdPersonAmmoComponent(GunData data, Player player) {
        return data == this.getGunData(JAM_WEAPON) ? this.jamLabel(data) : super.thirdPersonAmmoComponent(data, player);
    }

    /**
     * In singleplayer the client reads the very NBT the server thread is writing, and SBW's IntValue.get() is not atomic:
     * it can throw while a value is being removed. The next frame reads it fine.
     */
    public static int ammo(GunData gun, int fallback) {
        try {
            return gun.ammo.get();
        } catch (NullPointerException raced) {
            return fallback;
        }
    }

    private Component jamLabel(GunData data) {
        String state = switch (this.jamState()) {
            // warm-up from 0 to 100 %
            case JAM_WARMING -> " WARM " + Mth.clamp(
                    100 * (this.level().getGameTime() - this.jamWarmStart) / JAM_WARMUP, 0, 100) + "%";
            case JAM_ON -> " ON";
            default -> "";
        };
        return Component.translatable("weapon.ultimaratio.jam").append(" " + ammo(data, 0) + "%" + state);
    }

    /** Client-only, for the loadout screen's copy: it never ticks, so the gear clip is started by hand. */
    public void previewGear(boolean up) {
        VehicleAnimationInstance<?> anim = this.getAnim();
        VehicleAnimationContext<?> ctx = anim == null ? null : anim.getContext();
        if (ctx != null) {
            ctx.stopAnimation(up ? this.gearDownAnim() : this.gearUpAnim(), 0);
            ctx.playAnimation(up ? this.gearUpAnim() : this.gearDownAnim(), AnimationPlayType.PLAY_ONCE_HOLD, 0);
        }
    }

    /** A new loadout (SBW's Override) changes magazines and fire positions, but SBW keeps its weapon map cached. */
    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (JAM.equals(key) && this.jamState() == JAM_WARMING && this.level().isClientSide()) {
            this.jamWarmStart = this.level().getGameTime();
        }
        if (VehicleEntity.OVERRIDE.equals(key)) {
            this.setGunDataMap(new LinkedHashMap<>(this.getGunDataMap()));
        }
    }

    /** Client-only: false once the power gauge has dropped to 0 (and before it has risen on ignition). */
    public boolean engineSoundOn() {
        return this.cockpitSoundRunning;
    }

    /** Outside loop is muted in the cockpit, where RafaleSounds plays the inside one, and when the gauge is at 0. */
    @Override
    public float getEngineSoundVolume() {
        if (this.level().isClientSide() && (!this.cockpitSoundRunning
                || com.nokosse.ultimaratio.client.RafaleSounds.inCockpit(this))) {
            return 0F;
        }
        return super.getEngineSoundVolume() * (this.level().isClientSide() ? 1F - this.idle3pFade : 1F);
    }

    /** Fuel burn grows with what hangs under the jet: x1 clean, x2 fully loaded. SBW keeps one EngineInfo per vehicle. */
    private void burnForLoad() {
        var engine = this.getEngineInfo();
        if (engine != null && !Loadout.stations(this).isEmpty()) {
            engine.setEnergyCostRate(this.computed().getEngineInfo().get("EnergyCostRate").getAsDouble() * (1 + Loadout.load(this)));
        }
    }

    @Override
    public void baseTick() {
        super.baseTick();
        this.burnForLoad();
        if (!this.level().isClientSide) {
            this.tickGForce();
            // a saved loadout carries a copy of the seats, camera included: rebuild it from today's data
            if (this.tickCount == 1 && !Loadout.stations(this).isEmpty() && !this.getOverride().isEmpty()) {
                this.setOverride(Loadout.override(this, Loadout.current(this)));
            }
            if (!Loadout.stations(this).isEmpty()) {
                this.tickJammer();
            }
            // super.baseTick() just registered a visible radar entry: overwrite it in the same tick
            if (this.isAlive() && !(this.onGround() && this.isWreck()) && this.stealthy()) {
                this.registeringRadarEntry = true;
                ServerSyncedEntityHandler.register(this);
                this.registeringRadarEntry = false;
            }
            return;
        }
        com.nokosse.ultimaratio.client.JammerSounds.tick(this);

        this.idle3pFade = Mth.approach(this.idle3pFade,
                com.nokosse.ultimaratio.client.RafaleSounds.idle3pActive(this) ? 1F : 0F, 0.05F);

        // SBW's power only decays towards 0 (engineRunning() stays true for ages): the engine sounds count as "off" once
        // the gauge reads 0. Hysteresis so the sounds do not flicker around the threshold.
        float power = Math.abs(this.getPower());
        boolean running = this.cockpitSoundRunning ? power > ENGINE_OFF_POWER : power > ENGINE_OFF_POWER * 2;
        this.shake = Mth.approach(this.shake,
                com.nokosse.ultimaratio.client.RafaleSounds.inCockpit(this) && this.getPower() > 1F && running
                        ? 1F : 0F, 0.1F);

        if (running && !this.cockpitSoundRunning) {
            com.nokosse.ultimaratio.client.RafaleSounds.start(this);
        } else if (!running && this.cockpitSoundRunning) {
            com.nokosse.ultimaratio.client.RafaleSounds.stop(this);
        }
        this.cockpitSoundRunning = running;

        this.reactorSpinO = this.reactorSpin;
        this.reactorSpin = (this.reactorSpin + 10F + 60F * (float) this.getDeltaMovement().length()) % 360F;

        // Reheat stage 0..1, only while accelerating (forward key). Forward + sprint = full reheat at any speed.
        // Otherwise a violet cone fading in from FADE_IN_KMH, then partial reheat past the dry top speed, growing with speed (absoluteSpeed is blocks/tick * 72 = km/h).
        double kmh = this.getAbsoluteSpeed() * 72;
        boolean throttle = this.forwardInputDown();
        float target = !throttle ? 0F
                : this.sprintInputDown() ? 1F
                : kmh <= DRY_MAX_KMH ? 0.2F * (float) Mth.clamp((kmh - FADE_IN_KMH) / (DRY_MAX_KMH - FADE_IN_KMH), 0, 1)
                : 0.2F + 0.35F * (float) Mth.clamp((kmh - DRY_MAX_KMH) / 330.0, 0, 1);
        this.afterburnerO = this.afterburner;
        // eased both ways (Z / Ctrl pressed or released): 10 % of the gap per tick, ~1.5 s to settle
        this.afterburner += (target - this.afterburner) * 0.1F;
        this.nozzleOpenO = this.nozzleOpen;
        this.nozzleOpen = Mth.approach(this.nozzleOpen, target == 1F ? 2F : 0F, 1F / 20F);

        float gearRot = this.getSynchedGearRot();
        boolean gearMoving = com.nokosse.ultimaratio.client.RafaleSounds.gearMoving(this);
        if (gearMoving != this.gearWasMoving) {
            this.gearWasMoving = gearMoving;
            com.nokosse.ultimaratio.client.RafaleSounds.gear(this, gearMoving);
        }
        boolean up = this.getGearUp();
        boolean gearUp = (up && gearRot > 0 && gearRot < 1) || gearRot == 1f;
        boolean gearDown = (!up && gearRot > 0 && gearRot < 1) || gearRot == 0f;

        VehicleAnimationInstance<?> anim = this.getAnim();
        VehicleAnimationContext<?> ctx = anim == null ? null : anim.getContext();
        if (ctx == null) {
            return;
        }
        if (gearUp && !this.getWasGearUp()) {
            ctx.stopAnimation(this.gearDownAnim(), 0);
            ctx.playAnimation(this.gearUpAnim(), AnimationPlayType.PLAY_ONCE_HOLD, 0);
            this.setWasGearUp(true);
        } else if (gearDown && this.getWasGearUp()) {
            ctx.stopAnimation(this.gearUpAnim(), 0);
            ctx.playAnimation(this.gearDownAnim(), AnimationPlayType.PLAY_ONCE_HOLD, 0);
            this.setWasGearUp(false);
        }

        // Eurofighter air brake: out while the pilot holds the brake key (Shift), stowed when released (only if it was out).
        boolean brake = this.downInputDown() && this.getType() == com.nokosse.ultimaratio.init.ModEntities.EUROFIGHTER.get();
        if (brake != this.airBrakeOut) {
            this.airBrakeOut = brake;
            ctx.stopAnimation(brake ? "animation.rafale.air_brake_down" : "animation.rafale.air_brake_up", 0);
            ctx.playAnimation(brake ? "animation.rafale.air_brake_up" : "animation.rafale.air_brake_down", AnimationPlayType.PLAY_ONCE_HOLD, 0);
        }
    }
}
