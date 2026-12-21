package io.github.bogdanvelicu.kelpie.util.input;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;

import java.util.function.Function;

/**
 * The vanilla key mappings {@link InputManager} can drive. Each resolves to the player's own
 * {@link KeyMapping} from {@link Options}, so whatever the player bound (or left unbound) is irrelevant —
 * the framework writes the mapping's pressed state, not a physical key.
 */
public enum InputKey {
    FORWARD(o -> o.keyUp),
    BACK(o -> o.keyDown),
    LEFT(o -> o.keyLeft),
    RIGHT(o -> o.keyRight),
    JUMP(o -> o.keyJump),
    SNEAK(o -> o.keyShift),
    SPRINT(o -> o.keySprint),
    /** Left mouse: attack an entity / mine the looked-at block. */
    ATTACK(o -> o.keyAttack),
    /** Right mouse: use the held item / interact with the looked-at block or entity. */
    USE(o -> o.keyUse);

    /** The four horizontal movement keys. */
    public static final InputKey[] MOVEMENT = {FORWARD, BACK, LEFT, RIGHT};

    private final Function<Options, KeyMapping> resolver;

    InputKey(Function<Options, KeyMapping> resolver) {
        this.resolver = resolver;
    }

    /** The live vanilla mapping, or {@code null} before the options are loaded. */
    public KeyMapping mapping() {
        Options options = Minecraft.getInstance().options;
        return options == null ? null : resolver.apply(options);
    }
}
