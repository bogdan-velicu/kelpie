package io.github.bogdanvelicu.kelpie.setting;

import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StringListSettingTest {
    private static List<String> load(String raw) {
        StringListSetting s = new StringListSetting("List", "");
        s.deserialize(raw);
        return s.get();
    }

    @Test
    void anyEntrySurvivesSavingAndLoading() throws Exception {
        List<String> entries = List.of("130, 154, -30", "plain", "a,b", ",", ",,", "back\\slash", "ends with \\", "\\,",
                "\\\\", " spaces around ", "  ", "in  side", "Rampart's Quarry: 1, 2, 3", "é=:#!");
        StringListSetting saved = new StringListSetting("List", "");
        saved.set(entries);
        // Through a properties file, as the config is.
        Properties out = new Properties();
        out.setProperty("list", saved.serialize());
        StringWriter file = new StringWriter();
        out.store(file, null);
        Properties in = new Properties();
        in.load(new StringReader(file.toString()));
        assertEquals(entries, load(in.getProperty("list")));
    }

    @Test
    void listsSavedWithoutEscapesStillLoad() {
        assertEquals(List.of("Ruby", "Topaz", "minecraft:stone"), load("Ruby, Topaz ,minecraft:stone"));
        assertEquals(List.of("a", "b"), load("a,,b,"));
        assertEquals(List.of("a\\b"), load("a\\b"));
        assertEquals(List.of(), load(""));
    }
}
