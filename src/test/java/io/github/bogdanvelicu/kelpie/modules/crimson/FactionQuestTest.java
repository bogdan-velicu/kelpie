package io.github.bogdanvelicu.kelpie.modules.crimson;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

class FactionQuestTest {
    @Test
    void questsAreReadFromTheTab() {
        List<String> tab = List.of("Area: Crimson Isle", "Faction Quests:", " ✖ Rescue Mission",
                " §a✔ Digested Mushrooms x20", " ✖ Slugfish x1", " ✖ Ashfang", " ✖ Mastery Rank B",
                " ✖ Kill Kuudra Hot Tier", "Mage Reputation:", " 19,130");
        List<FactionQuest> q = FactionQuest.parse(tab);
        assertEquals(6, q.size());
        assertEquals(new FactionQuest("Rescue Mission", 1, false, FactionQuest.Kind.RESCUE), q.get(0));
        assertEquals(new FactionQuest("Digested Mushrooms", 20, true, FactionQuest.Kind.FETCH_OR_FISH), q.get(1));
        assertEquals(FactionQuest.Kind.MINIBOSS, q.get(3).kind());
        assertEquals(new BlockPos(-484, 136, -1015), q.get(3).place());
        assertEquals(FactionQuest.Kind.DOJO, q.get(4).kind());
        assertEquals(FactionQuest.Kind.KUUDRA, q.get(5).kind());
        assertNull(q.get(2).place());
    }

    @Test
    void noWidgetNoQuests() {
        assertEquals(List.of(), FactionQuest.parse(List.of("Area: Hub")));
    }
}
