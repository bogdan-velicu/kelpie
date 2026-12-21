package io.github.bogdanvelicu.kelpie.util.hypixel;

import io.github.bogdanvelicu.kelpie.util.hypixel.NpcTags.Body;
import io.github.bogdanvelicu.kelpie.util.hypixel.NpcTags.BodyKind;
import io.github.bogdanvelicu.kelpie.util.hypixel.NpcTags.Line;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which floating names belong to an NPC worth remembering. */
class NpcTagsTest {
    private static final Set<String> PLAYERS = Set.of("SomePlayer", "Al");

    private static List<String> npcs(List<Line> lines, Body... bodies) {
        return NpcTags.npcs(lines, List.of(bodies), PLAYERS).stream().map(NpcTags.Found::name).toList();
    }

    private static Line line(String text, double y) {
        return new Line(text, new Vec3(10, y, 30));
    }

    private static Body body(BodyKind kind) {
        return new Body(kind, new Vec3(10, 100, 30));
    }

    @Test
    void aNameOverAClickLineIsAnNpc() {
        assertEquals(List.of("Jerry"), npcs(List.of(line("Jerry", 102.2), line("CLICK", 101.9)), body(BodyKind.OTHER)));
        // also without any body loaded, and with a line above the name
        assertEquals(List.of("Jerry"), npcs(List.of(line("NEW UPDATE", 102.5), line("Jerry", 102.2), line("RIGHT CLICK", 101.9))));
    }

    @Test
    void aVillagerOrAPlayerModelNpcNeedsNoClickLine() {
        assertEquals(List.of("Jerry"), npcs(List.of(line("Jerry", 102)), body(BodyKind.VILLAGER)));
        assertEquals(List.of("Baker"), npcs(List.of(line("Baker", 102)), body(BodyKind.NPC_PLAYER)));
        var found = NpcTags.npcs(List.of(line("Jerry", 102)), List.of(body(BodyKind.VILLAGER)), PLAYERS);
        assertEquals(new Vec3(10, 100, 30), found.getFirst().pos(), "it stands where its body does");
    }

    @Test
    void nothingElseIsRemembered() {
        assertEquals(List.of(), npcs(List.of(line("[Lv25] Goblin 100/100❤", 102)), body(BodyKind.NPC_PLAYER)));
        assertEquals(List.of(), npcs(List.of(line("Goblin 25,000❤", 102)), body(BodyKind.NPC_PLAYER)));
        assertEquals(List.of(), npcs(List.of(line("Zombie", 102)), body(BodyKind.OTHER)));
        assertEquals(List.of(), npcs(List.of(line("[Lv100] Bee", 102)), body(BodyKind.OTHER)));
        assertEquals(List.of(), npcs(List.of(line("✧1,234✧", 102), line("5,678", 101)), body(BodyKind.NPC_PLAYER)));
        assertEquals(List.of(), npcs(List.of(line("Some hologram", 102))));
        assertEquals(List.of(), npcs(List.of(line("This location isn't perfect! :(", 102)), body(BodyKind.NPC_PLAYER)));
        assertEquals(List.of(), npcs(List.of(line("03:27", 102), line("CLICK", 101.8))));
    }

    @Test
    void aRealPlayersNameNever() {
        assertEquals(List.of(), npcs(List.of(line("SomePlayer", 102), line("CLICK", 101.8)), body(BodyKind.NPC_PLAYER)));
        assertEquals(List.of(), npcs(List.of(line("someplayer's Shop", 102), line("CLICK", 101.8))));
        assertEquals(List.of(), npcs(List.of(line("Greeter", 102)), body(BodyKind.REAL_PLAYER)));
        // two letters are part of too many names to go by
        assertEquals(List.of("Al Baker"), npcs(List.of(line("Al Baker", 102), line("CLICK", 101.8))));
    }

    @Test
    void theLowestLineOverABodyIsItsName() {
        assertEquals(List.of("Baker"), npcs(List.of(line("Bread and more", 102.4), line("Baker", 102.1)), body(BodyKind.NPC_PLAYER)));
    }

    @Test
    void hints() {
        assertTrue(NpcTags.isHint("CLICK") && NpcTags.isHint("Right Click") && NpcTags.isHint("NEW") && NpcTags.isHint("!"));
        assertFalse(NpcTags.isHint("Newt"));
    }

    @Test
    void iconsAndCountersAreNoNames() {
        for (String t : new String[] {"Goblin \uE010", "\uE067 Village", "☠ Skeleton", "Coins 25", "+5 Kills", "Wave 3", "Tokens 1,200"}) {
            assertFalse(NpcTags.isName(t, Set.of()), t);
        }
        assertTrue(NpcTags.isName("\"Hunter\" Tobias", Set.of()));
        assertTrue(NpcTags.isName("Sor'Hen", Set.of()));
    }

    @Test
    void playersInTheTabListsOwnLines() {
        assertEquals("Some_Player", NpcTags.playerIn("[441] Some_Player"));
        assertEquals("Some_Player", NpcTags.playerIn(" [7] Some_Player \uE020 (AFK)"));
        assertEquals("Some_Player", NpcTags.playerIn("[441] [MVP+] Some_Player"));
        assertEquals("", NpcTags.playerIn("Area: Hub"));
        assertEquals("", NpcTags.playerIn("Mithril Miner: 45%"));
    }
}
