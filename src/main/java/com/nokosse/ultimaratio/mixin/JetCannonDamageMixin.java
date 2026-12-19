package com.nokosse.ultimaratio.mixin;

import com.atsuishio.superbwarfare.data.vehicle.subdata.VehicleType;
import com.atsuishio.superbwarfare.entity.projectile.SmallCannonShellEntity;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.nokosse.ultimaratio.UltimaRatioConfig;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Dogfights with guns only never ended: an aircraft's cannon does more damage to another aircraft (config), applied after
 * the target's own damage modifiers so it is a true multiple. Ground targets, helicopters and troops are unchanged.
 * ModifyExpressionValue, not Redirect: FCP already redirects this same call and two redirects crash at load.
 */
@Mixin(value = VehicleEntity.class, remap = false)
public abstract class JetCannonDamageMixin {
    @ModifyExpressionValue(method = {"hurt", "m_6469_"}, remap = false, at = @At(value = "INVOKE", remap = false,
            target = "Lcom/atsuishio/superbwarfare/entity/vehicle/damage/DamageModifier;compute(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;F)F"))
    private float ultimaratio$airToAirCannon(float damage, @Local(argsOnly = true) DamageSource source) {
        VehicleEntity target = (VehicleEntity) (Object) this;
        if (source.getDirectEntity() instanceof SmallCannonShellEntity && source.getEntity() != null
                && source.getEntity().getVehicle() instanceof VehicleEntity shooter
                && shooter.computed().getType() == VehicleType.AIRPLANE
                && target.computed().getType() == VehicleType.AIRPLANE) {
            damage *= UltimaRatioConfig.JET_CANNON_AIR_MULTIPLIER.get().floatValue();
        }
        return damage;
    }
}
