package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;

/**
 * Settings that several modules show and that have one value for all of them: changed in one, changed in each. A module
 * adds one with {@code shared(...)}; the config keeps the value once ({@link io.github.bogdanvelicu.kelpie.setting.Setting#sharedBy}).
 */
public final class SharedSettings {
    /** What the config keeps them under, in place of a module's name. */
    public static final String MACROS = "All Macros";
    public static final String EXPERIMENTS = "All Experiments";

    public static final NumberSetting TURN_TIME = new NumberSetting("Turn Time",
            "How long turning to a block or a spot takes: 2 is twice as long, 0.5 half. The same for every macro.", 1, 0.3, 3, 0.05)
            .sharedBy(MACROS);
    public static final BooleanSetting ALLOW_TELEPORTING = new BooleanSetting("Allow Teleporting",
            "Teleport with an Aspect of the End or Void on the hotbar wherever that is faster than running. "
                    + "Off: always on foot. The same for every macro.", true)
            .sharedBy(MACROS);
    public static final NumberSetting MANA_RESERVE = new NumberSetting("Mana Reserve",
            "Mana a teleport must leave behind; below it you walk. The same for every macro.", 0, 0, 2000, 10)
            .sharedBy(MACROS);
    public static final NumberSetting CLICK_DELAY = new NumberSetting("Click Delay",
            "Ticks between two clicks (20 ticks = 1s). The same for every experiment.", 4, 1, 20, 1)
            .sharedBy(EXPERIMENTS);

    private SharedSettings() {
    }
}
