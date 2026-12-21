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
}
