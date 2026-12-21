package io.github.bogdanvelicu.kelpie.setting;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StringSettingTest {
    @Test
    void savesAndLoadsTheTextAsItIs() {
        StringSetting s = new StringSetting("Name", "", "Kelpie", 12);
        for (String value : new String[] {"a, b\\c", " x ", ""}) {
            s.set(value);
            StringSetting loaded = new StringSetting("Name", "", "Kelpie", 12);
            loaded.deserialize(s.serialize());
            assertEquals(value, loaded.get());
        }
    }

    @Test
    void keepsToItsLength() {
        StringSetting s = new StringSetting("Name", "", "Kelpie", 4);
        s.set("abcdef");
        assertEquals("abcd", s.get());
        s.set(null);
        assertEquals("", s.get());
        s.deserialize(null);
        assertEquals("", s.get());
    }

    @Test
    void neverCutsACharacterInHalf() {
        StringSetting s = new StringSetting("Name", "", "Kelpie", 4);
        s.set("abc\uD83D\uDC0E");
        assertEquals("abc", s.get());
        s.set("ab\uD83D\uDC0Ec");
        assertEquals("ab\uD83D\uDC0E", s.get());
    }
}
