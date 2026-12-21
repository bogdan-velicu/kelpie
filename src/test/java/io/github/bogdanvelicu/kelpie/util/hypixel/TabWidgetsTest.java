package io.github.bogdanvelicu.kelpie.util.hypixel;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class TabWidgetsTest {
    @Test
    void playerEntriesAreLeftOut() {
        List<String> tab = List.of("Players (3)", "[312] Alex_Two ♲", "[90] bob", "", "Area: Crimson Isle",
                " Bobby: 3", "Faction Quests:", " Kill 10 Smoldering Blaze");
        assertEquals(List.of("Players (3)", "Area: Crimson Isle", "Bobby: 3", "Faction Quests:", "Kill 10 Smoldering Blaze"),
                TabWidgets.withoutPlayers(tab, List.of("Alex_Two", "bob")));
    }

    @Test
    void sectionEndsAtTheNextWidget() {
        List<String> tab = List.of("Area: Crimson Isle", "Faction Quests:", " §aKill 10 Smoldering Blaze §7(3/10)",
                " Fetch 3 Magmag Hide", "Reputation:", " Mage: 1,200");
        assertEquals(List.of("Kill 10 Smoldering Blaze (3/10)", "Fetch 3 Magmag Hide"),
                TabWidgets.section(tab, "Faction Quests:"));
        assertEquals(List.of("Mage: 1,200"), TabWidgets.section(tab, "Reputation:"));
        assertEquals(List.of(), TabWidgets.section(tab, "Commissions:"));
    }
}
