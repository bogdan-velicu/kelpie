package io.github.bogdanvelicu.kelpie.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Raw access to a {@link KeyMapping}'s pressed state and pending click count, for
 * {@code util/input/InputManager}. Writing {@code isDown} directly (instead of {@code setDown}) matters
 * for {@code ToggleKeyMapping} (sprint/sneak in toggle mode), whose {@code setDown(true)} <i>flips</i> the
 * state rather than setting it. Field names verified identical on 26.2 and 26.4.
 */
@Mixin(KeyMapping.class)
public interface KeyMappingAccessor {
    @Accessor("isDown")
    void kelpie$setDownRaw(boolean down);

    @Accessor("key")
    InputConstants.Key kelpie$getKey();

    @Accessor("clickCount")
    int kelpie$getClickCount();

    @Accessor("clickCount")
    void kelpie$setClickCount(int count);
}
