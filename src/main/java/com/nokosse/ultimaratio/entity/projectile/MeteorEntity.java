package com.nokosse.ultimaratio.entity.projectile;

import com.atsuishio.superbwarfare.entity.projectile.Ru9m100MissileEntity;
import com.atsuishio.superbwarfare.resource.model.ProjectileModelReloadListener;
import com.github.mcmodderanchor.simplebedrockmodel.v2.common.model.baked.BakedBedrockModel;
import com.github.mcmodderanchor.simplebedrockmodel.v2.common.model.runtime.BakedModelInstance;
import net.minecraft.resources.ResourceLocation;
import com.atsuishio.superbwarfare.tools.EntityFindUtil;
import com.nokosse.ultimaratio.entity.RafaleEntity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** METEOR: reuses SBW's missile guidance (Ru9m100), only the model differs. */
public class MeteorEntity extends Ru9m100MissileEntity {
    private static final ResourceLocation MODEL = new ResourceLocation("ultimaratio", "projectile/meteor");
    private static final float MAX_TURN = 3F;

    public MeteorEntity(EntityType<? extends MeteorEntity> type, Level level) {
        super(type, level);
    }

    @Override
    public BakedModelInstance getModelInstance() {
        BakedBedrockModel baked = ProjectileModelReloadListener.INSTANCE.getModel(MODEL);
        return baked == null ? super.getModelInstance() : baked.createInstance();
    }

    /** A radar missile locks beyond view: it turns far less than the infrared ones (SBW allows 15 degrees a tick). */
    @Override
    public void turn(Vec3 direction, float degrees) {
        super.turn(direction, Math.min(degrees, MAX_TURN));
    }

    /** The target switched its jamming pod on: the missile flies straight on, and never takes it back. */
    private boolean jammed;

    @Override
    public void tick() {
        if (!this.level().isClientSide && !this.jammed
                && EntityFindUtil.findEntity(this.level(), this.getTargetUUID()) != null
                && EntityFindUtil.findEntity(this.level(), this.getTargetUUID()).getRootVehicle() instanceof RafaleEntity jet
                && jet.jamState() == RafaleEntity.JAM_ON) {
            this.jammed = true;
        }
        if (!this.jammed) {
            super.tick();
            return;
        }
        this.setTargetUUID("none");
        // without a target SBW gives no thrust: keep the heading and speed it had
        Vec3 velocity = this.getDeltaMovement();
        super.tick();
        this.setDeltaMovement(velocity);
    }

    @Override
    public int getHiddenTicks() {
        return 0;
    }
}
