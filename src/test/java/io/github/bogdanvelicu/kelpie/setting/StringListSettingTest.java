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

    private static StringListSetting mobs(String raw) {
        StringListSetting s = new StringListSetting("Mobs", "", List.of("Automaton")).checkable();
        s.deserialize(raw);
        return s;
    }

    @Test
    void anUntickedEntryStaysInTheListAndOffAfterSaving() {
        StringListSetting s = mobs("Automaton, Zealot Bruiser"); // as a text setting saved it
        s.setActive("Automaton", false);
        assertEquals(List.of("Automaton", "Zealot Bruiser"), s.get());
        assertEquals(List.of("Zealot Bruiser"), s.active());
        StringListSetting again = mobs(s.serialize());
        assertEquals(s.get(), again.get());
        assertEquals(s.active(), again.active());
        again.setActive("automaton", true);
        assertEquals("Automaton,Zealot Bruiser", again.serialize());
    }

    @Test
    void oddNamesKeepTheirBoxToo() {
        StringListSetting s = mobs("");
        List<String> odd = List.of("!bang", "\\!both", "a,b", " spaces ");
        s.set(odd);
        odd.forEach(e -> s.setActive(e, false));
        s.setActive("a,b", true);
        StringListSetting again = mobs(s.serialize());
        assertEquals(odd, again.get());
        assertEquals(List.of("a,b"), again.active());
        s.setActive("\\!both", true);
        assertEquals(List.of("\\!both", "a,b"), mobs(s.serialize()).active());
    }

    @Test
    void addedAgainAnEntryIsTicked() {
        StringListSetting s = mobs("Automaton");
        s.setActive("Automaton", false);
        s.remove(0);
        s.add("automaton, Zealot, zealot,");
        assertEquals(List.of("automaton", "Zealot"), s.get());
        assertEquals(s.get(), s.active());
    }
}
