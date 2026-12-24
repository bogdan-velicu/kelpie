package io.github.bogdanvelicu.kelpie.modules.slayer;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaddoxCallTest {
    private static final MaddoxCall.Menu SLAYER = new MaddoxCall.Menu(1, "Slayer", List.of(
            new MaddoxCall.Item(10, "☠ Revenant Horror", "Click to view boss!"),
            new MaddoxCall.Item(13, "☠ Voidgloom Seraph", "Click to view boss!")));
    private static final MaddoxCall.Menu TIERS = new MaddoxCall.Menu(2, "Voidgloom Seraph", List.of(
            new MaddoxCall.Item(11, "Voidgloom Seraph I", "Click to slay!"),
            new MaddoxCall.Item(13, "Voidgloom Seraph III", "Click to slay!"),
            new MaddoxCall.Item(14, "Voidgloom Seraph IV", "Click to slay!")));
    private static final MaddoxCall.Menu CONFIRM = new MaddoxCall.Menu(3, "Confirm", List.of(
            new MaddoxCall.Item(11, "Confirm", ""), new MaddoxCall.Item(15, "Cancel", "")));

    private final List<String> commands = new ArrayList<>();
    private final List<Integer> clicks = new ArrayList<>();
    private final MaddoxCall call = new MaddoxCall(4, new Random(1));

    private String run(MaddoxCall.Menu menu, int ticks) {
        for (int i = 0; i < ticks; i++) {
            String problem = call.tick(menu, commands::add, clicks::add);
            if (problem != null) {
                return problem;
            }
        }
        return null;
    }

    @Test
    void ringsAndGoesThroughTheMenus() {
        assertNull(run(null, 60));
        assertEquals(List.of("call slayer"), commands);
        assertNull(run(SLAYER, 3));
        assertTrue(clicks.isEmpty(), "nobody clicks at once");
        assertNull(run(SLAYER, 17));
        assertNull(run(TIERS, 20));
        assertNull(run(CONFIRM, 20));
        assertEquals(List.of(13, 14, 11), clicks);
        assertNull(run(null, 40));
        assertEquals(1, commands.size(), "it waits for the quest");
    }

    @Test
    void ringsAgainAndGivesUp() {
        String problem = run(null, 5 * MaddoxCall.NO_ANSWER);
        assertEquals(MaddoxCall.CALLS, commands.size());
        assertTrue(problem != null && problem.contains("phone"), problem);
    }

    @Test
    void saysWhatIsInTheWay() {
        String poor = run(new MaddoxCall.Menu(2, "Voidgloom Seraph", List.of(new MaddoxCall.Item(14, "Voidgloom Seraph IV", "Cannot afford quest!"))), 30);
        assertTrue(poor.contains("Cannot afford quest!"), poor);
        assertTrue(clicks.isEmpty());
    }

    @Test
    void aMenuWithoutTheQuestIsNotClicked() {
        String problem = run(new MaddoxCall.Menu(1, "Slayer", List.of(new MaddoxCall.Item(4, "Slayer Leaderboards", "Click to view!"))), 100);
        assertTrue(problem.contains("nothing to start"), problem);
        assertTrue(clicks.isEmpty());
    }

    /** Neither the player's own menus nor a question about something else. */
    @Test
    void otherMenusAreLeftAlone() {
        assertNull(run(new MaddoxCall.Menu(1, "Large Chest", List.of(new MaddoxCall.Item(1, "Confirm", ""))), 300));
        run(CONFIRM, 100);
        assertTrue(clicks.isEmpty());
    }

    @Test
    void claimsWhatIsLeftOfTheLastQuest() {
        assertNull(run(new MaddoxCall.Menu(1, "Slayer", List.of(new MaddoxCall.Item(13, "Boss slain!", "Click to claim reward!"))), 20));
        assertEquals(List.of(13), clicks);
    }
}
