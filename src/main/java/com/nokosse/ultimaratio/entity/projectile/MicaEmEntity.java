package com.nokosse.ultimaratio.entity.projectile;

import com.atsuishio.superbwarfare.resource.model.ProjectileModelReloadListener;
import com.github.mcmodderanchor.simplebedrockmodel.v2.common.model.baked.BakedBedrockModel;
import com.github.mcmodderanchor.simplebedrockmodel.v2.common.model.runtime.BakedModelInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;

/** MICA EM: the radar MICA, flies and gets jammed like the METEOR. */
public class MicaEmEntity extends MeteorEntity {
    private static final ResourceLocation MODEL = new ResourceLocation("ultimaratio", "projectile/mica_em");

    public MicaEmEntity(EntityType<? extends MicaEmEntity> type, Level level) {
        super(type, level);
    }

    @Override
    public BakedModelInstance getModelInstance() {
        BakedBedrockModel baked = ProjectileModelReloadListener.INSTANCE.getModel(MODEL);
        return baked == null ? super.getModelInstance() : baked.createInstance();
    }
}
