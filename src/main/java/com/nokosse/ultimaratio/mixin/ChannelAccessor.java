package com.nokosse.ultimaratio.mixin;

import com.mojang.blaze3d.audio.Channel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** For the muffled hearing of a G-LOC. */
@Mixin(Channel.class)
public interface ChannelAccessor {
    @Accessor("source")
    int ultimaratio$source();
}
