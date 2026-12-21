package io.github.bogdanvelicu.kelpie.mixin;

import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The rotation last sent to the server (same fields on 26.2 and 26.4): what a teleport click is aimed with. */
@Mixin(LocalPlayer.class)
public interface LocalPlayerAccessor {
    @Accessor("yRotLast")
    float kelpie$yRotLast();

    @Accessor("xRotLast")
    float kelpie$xRotLast();
}
