package com.nokosse.ultimaratio.entity;

import com.atsuishio.superbwarfare.client.animation.AnimationPlayType;
import com.nokosse.ultimaratio.inventory.F35Menu;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * F-35A Lightning II: the Rafale's flight model, sounds and gear (RafaleEntity), plus radar stealth with the gear up and the bays
 * closed, a one-row magazine menu, and internal weapon bays that open when a bay weapon (AIM-120 or bombs, slots 2-3) is selected.
 */
public class F35Entity extends RafaleEntity {
    private static final String BAY_OPEN_ANIM = "animation.f35a.bay_open";
    private static final String BAY_CLOSE_ANIM = "animation.f35a.bay_close";

    /** Client-only: bays were open last tick. */
    private boolean bayWasOpen;

    public F35Entity(EntityType<? extends F35Entity> type, Level level) {
        super(type, level);
    }

    @Override
    public @Nullable AbstractContainerMenu createMenu(int id, @NotNull Inventory inventory, @NotNull Player player) {
        return player.isSpectator() ? null : new F35Menu(id, inventory, this.getId());
    }

    @Override
    protected String gearUpAnim() {
        return "animation.f35a.gear_up";
    }

    @Override
    protected String gearDownAnim() {
        return "animation.f35a.gear_down";
    }

    /** Radar stealth with the gear up and the bays closed. */
    @Override
    protected boolean stealthy() {
        return this.getSynchedGearRot() >= 1F && !this.bayOpen();
    }

    /** The bays are open while a bay weapon (AIM-120 or bombs, slots 2-3) is selected. */
    private boolean bayOpen() {
        return this.getSelectedWeapon(0) > 0;
    }

    @Override
    public void baseTick() {
        super.baseTick();
        if (!this.level().isClientSide) {
            return;
        }
        var anim = this.getAnim();
        var ctx = anim == null ? null : anim.getContext();
        if (ctx == null) {
            return;
        }
        boolean open = this.bayOpen();
        if (open != this.bayWasOpen) {
            this.bayWasOpen = open;
            ctx.stopAnimation(open ? BAY_CLOSE_ANIM : BAY_OPEN_ANIM, 0);
            ctx.playAnimation(open ? BAY_OPEN_ANIM : BAY_CLOSE_ANIM, AnimationPlayType.PLAY_ONCE_HOLD, 0);
        }
    }
}
