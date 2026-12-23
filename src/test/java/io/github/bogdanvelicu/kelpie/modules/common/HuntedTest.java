package io.github.bogdanvelicu.kelpie.modules.common;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HuntedTest {
    @Test
    void hypixelsWarningIsKnown() {
        assertTrue(Hunted.warns("Some_Player1 is currently Hunting this monster with a Huntaxe. Don't kill it!"));
        assertTrue(Hunted.warns("[MVP+] Some_Player1 is currently Hunting this monster with a Huntaxe. Don't kill it!"));
    }

    @Test
    void aPlayerWritingItIsNoWarning() {
        assertFalse(Hunted.warns("[210] Some_Player1: Other is currently Hunting this monster with a Huntaxe. Don't kill it!"));
        assertFalse(Hunted.warns("Some_Player1: is currently Hunting this monster"));
    }

    @Test
    void everyHuntaxeIsOne() {
        assertTrue(Hunted.huntaxe("Worn Huntaxe - Genesis"));
        assertTrue(Hunted.huntaxe("Fabled Prime Huntaxe - Nex Titanum"));
        assertFalse(Hunted.huntaxe("Atomsplit Katana"));
    }
}
