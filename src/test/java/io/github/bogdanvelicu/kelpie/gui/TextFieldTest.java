package io.github.bogdanvelicu.kelpie.gui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TextFieldTest {
    @Test
    void neverTypesHalfACharacterNorPastTheLimit() {
        TextField f = new TextField(4);
        f.type("abc\uD83D\uDC0E");
        assertEquals("abc", f.text());
        f.type("d");
        assertEquals("abcd", f.text());
        f.set("ab");
        f.type("\uD83D\uDC0E");
        assertEquals("ab\uD83D\uDC0E", f.text());
    }

    @Test
    void whatDoesNotFitEndsThePaste() {
        TextField f = new TextField(2);
        f.type("a\uD83D\uDC0Eb");
        assertEquals("a", f.text());
    }
}
