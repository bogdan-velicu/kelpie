package io.github.bogdanvelicu.kelpie.config;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigLoadTest {
    private static final class Probe extends Module {
        final BooleanSetting flag = bool("Flag", "A flag.", false);
        final NumberSetting amount = number("Amount", "An amount.", 5.0, 0.0, 10.0, 1.0);

        Probe() {
            super("Probe", Category.MISC, "Test module.");
        }
    }

    /** Writes {@code kv} (key, value, key, value, ...) the way ConfigManager does, and reads the file back. */
    private static Properties roundTrip(String... kv) throws IOException {
        Properties out = new Properties();
        for (int i = 0; i < kv.length; i += 2) {
            out.setProperty(kv[i], kv[i + 1]);
        }
        Path file = Files.createTempDirectory("kelpie-config").resolve("kelpie.properties");
        try (Writer w = Files.newBufferedWriter(file)) {
            out.store(w, "Kelpie configuration");
        }
        Properties in = new Properties();
        try (Reader r = Files.newBufferedReader(file)) {
            in.load(r);
        }
        return in;
    }

    @Test
    void unknownKeysAreIgnored() throws IOException {
        Properties props = roundTrip(
                "enabled::No Such Module", "true",
                "key::No Such Module", "key.keyboard.k",
                "set::No Such Module::No Such Setting", "42",
                "set::Probe::No Such Setting", "whatever",
                "gui::no_such_gui_pref", "1",
                "completely unknown line", "1");
        Probe probe = new Probe();

        assertDoesNotThrow(() -> ConfigManager.apply(props, List.of(probe)));

        assertFalse(probe.flag.get(), "an unknown setting key leaves the real settings at their defaults");
        assertEquals(5.0, probe.amount.getDouble(), 0.0);
        assertFalse(probe.isEnabled());
    }

    @Test
    void knownKeysStillApplyBesideUnknownOnes() throws IOException {
        Properties props = roundTrip(
                "set::No Such Module::Flag", "true",
                "set::Probe::Flag", "true",
                "set::Probe::Amount", "7.0");
        Probe probe = new Probe();

        ConfigManager.apply(props, List.of(probe));

        assertTrue(probe.flag.get());
        assertEquals(7.0, probe.amount.getDouble(), 0.0);
    }

    private static final class Sharer extends Module {
        final NumberSetting delay;

        Sharer(String name, NumberSetting delay) {
            super(name, Category.MISC, "Test module.");
            this.delay = shared(delay);
        }
    }

    @Test
    void sharedSettingsTakeTheHighestOldValue() throws IOException {
        Properties props = roundTrip(
                "config::version", "1",
                "set::Auto Chronomatron::Click Delay", "4.0",
                "set::Auto Ultrasequencer::Click Delay", "7.0",
                "set::Auto Superpairs::Click Delay", "broken");
        NumberSetting delay = new NumberSetting("Click Delay", "A delay.", 3, 1, 20, 1).sharedBy("All Experiments");
        Sharer one = new Sharer("Auto Chronomatron", delay);
        Sharer two = new Sharer("Auto Ultrasequencer", delay);

        ConfigManager.apply(props, List.of(one, two));

        assertEquals(7.0, one.delay.getDouble(), 0.0);
        assertEquals(7.0, two.delay.getDouble(), 0.0);
    }

    @Test
    void aNewConfigKeepsItsSharedValue() throws IOException {
        Properties props = roundTrip(
                "config::version", "2",
                "set::All Experiments::Click Delay", "2.0",
                "set::Auto Chronomatron::Click Delay", "9.0");
        NumberSetting delay = new NumberSetting("Click Delay", "A delay.", 3, 1, 20, 1).sharedBy("All Experiments");

        ConfigManager.apply(props, List.of(new Sharer("Auto Chronomatron", delay)));

        assertEquals(2.0, delay.getDouble(), 0.0);
    }

    @Test
    void theOldWeaponSlotIsDropped() throws IOException {
        Properties props = roundTrip(
                "config::version", "2",
                "set::Mob Farm::Weapon Slot", "3.0",
                "set::Mob Farm::Area Radius", "40.0",
                "set::Dwarven Commissions Macro::Weapon Slot", "2.0");

        ConfigManager.migrate(props);

        assertFalse(props.stringPropertyNames().stream().anyMatch(k -> k.contains("Weapon Slot")));
        assertEquals("40.0", props.getProperty("set::Mob Farm::Area Radius"));
    }

    private static final class Traveller extends Module {
        final BooleanSetting teleport;

        Traveller(String name, BooleanSetting teleport) {
            super(name, Category.MISC, "Test module.");
            this.teleport = shared(teleport);
        }
    }

    private static boolean teleportsAfter(String... saved) throws IOException {
        BooleanSetting teleport = new BooleanSetting("Allow Teleporting", "A switch.", true).sharedBy("All Macros");
        ConfigManager.apply(roundTrip(saved), List.of(new Traveller("Mining Macro", teleport), new Traveller("Nucleus Route", teleport)));
        return teleport.get();
    }

    @Test
    void travelModesBecomeOneSwitch() throws IOException {
        assertFalse(teleportsAfter("config::version", "2", "set::Mining Macro::Travel Mode", "0",
                "set::Commissions Macro::Travel Mode", "0", "set::Nucleus Route::Travel Mode", "0"), "walked everywhere");
        assertTrue(teleportsAfter("config::version", "2", "set::Mining Macro::Travel Mode", "0",
                "set::Commissions Macro::Travel Mode", "1"), "teleported in one macro");
        assertFalse(teleportsAfter("config::version", "3", "set::Mining Macro::Travel Mode", "0"), "a config from the version before");
        assertTrue(teleportsAfter("config::version", "2"), "never set");
        assertFalse(teleportsAfter("config::version", "4", "set::All Macros::Allow Teleporting", "false",
                "set::Nucleus Route::Travel Mode", "1"), "a new config keeps its own value");
    }
}
