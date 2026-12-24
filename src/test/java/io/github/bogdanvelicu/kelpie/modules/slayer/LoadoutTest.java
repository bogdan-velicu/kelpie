package io.github.bogdanvelicu.kelpie.modules.slayer;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoadoutTest {
    private static final Loadout.Item KATANA = new Loadout.Item(0, "VORPAL_KATANA", "Vorpal Katana",
            List.of("Damage: +190", "Deal +250% damage to Endermen.", "", "Ability: Soulcry RIGHT CLICK",
                    "Gain +300 Ferocity against Endermen for 4s", "Soulflow Cost: 1", "Mana Cost: 180", "Cooldown: 4s", "",
                    "EPIC SLAYER SWORD"));
    private static final Loadout.Item WAND = new Loadout.Item(3, "WAND_OF_ATONEMENT", "Wand of Atonement",
            List.of("Ability: Huge Heal RIGHT CLICK", "Heal 120❤ per second for 6s.", "Wand heals don't stack.",
                    "Vitality Cost: 25", "Cooldown: 1s"));
    private static final Loadout.Item SWORD = new Loadout.Item(4, "FLORID_ZOMBIE_SWORD", "Heroic Florid Zombie Sword",
            List.of("Ability: Instant Heal RIGHT CLICK", "Heal for 500❤ and heal players within 8", "blocks for 100❤.",
                    "Vitality Cost: 25"));
    private static final Loadout.Item ORB = new Loadout.Item(5, "OVERFLUX_POWER_ORB", "Overflux Power Orb",
            List.of("Ability: Deploy  RIGHT CLICK", "Place an orb for 1m buffing up to 5", "players within 18 blocks.",
                    "Mana Cost: 50% of max", "Vitality Cost: 50"));
    private static final Loadout.Item BOW = new Loadout.Item(1, "JUJU_SHORTBOW", "Rapid Juju Shortbow", List.of());

    @Test
    void readsTheOwnersHotbar() {
        Loadout l = Loadout.read(List.of(KATANA, BOW, WAND, SWORD, ORB), 7);
        assertEquals(1, l.bow());
        assertEquals(0, l.melee());
        assertEquals(new Loadout.Ability(0, "VORPAL_KATANA", 180, 4_000, 4_000, 0, 0, 0, true), l.soulcry());
        assertEquals(new Loadout.Ability(3, "WAND_OF_ATONEMENT", 0, 1_000, 6_000, 0, 0, 0, false, 25), l.wand());
        assertEquals(new Loadout.Ability(4, "FLORID_ZOMBIE_SWORD", 0, 1_000, 0, 0, 0, 0, false, 25), l.burst());
        assertEquals(new Loadout.Ability(5, "OVERFLUX_POWER_ORB", -50, 0, 60_000, 0, 0, 18, false, 50), l.orb());
        assertEquals(1_250, l.orb().manaOf(2_500));
    }

    @Test
    void aStarredKatanaIsOneToo() {
        Loadout l = Loadout.read(List.of(new Loadout.Item(6, "STARRED_ATOMSPLIT_KATANA", "Atomsplit Katana",
                List.of("Ability: Soulcry RIGHT CLICK", "Gain +400 Ferocity against Endermen for 4s", "Soulflow Cost: 2", "Mana Cost: 200",
                        "Cooldown: 4s", "", "LEGENDARY SLAYER SWORD"))), 0);
        assertEquals(6, l.melee());
        assertTrue(l.katana());
        assertEquals(200, l.soulcry().mana());
    }

    @Test
    void withoutAnyOfItTheHeldItemDoesAll() {
        Loadout l = Loadout.read(List.of(new Loadout.Item(2, "ASPECT_OF_THE_DRAGONS", "Aspect of the Dragons", List.of())), 2);
        assertEquals(-1, l.bow());
        assertEquals(2, l.melee());
        assertNull(l.soulcry());
        assertNull(l.wand());
        assertNull(l.orb());
    }

    @Test
    void theFirstKatanaHasNoSoulcry() {
        Loadout l = Loadout.read(List.of(new Loadout.Item(2, "VOIDWALKER_KATANA", "Voidwalker Katana", List.of("Damage: +80"))), 0);
        assertTrue(l.katana());
        assertNull(l.soulcry());
    }

    @Test
    void chargesRunOutAndComeBackOneByOne() {
        Loadout.Ability a = new Loadout.Ability(4, "", 0, 0, 0, 5, 15_000, 0, false);
        Recharge r = new Recharge();
        for (int i = 0; i < 5; i++) {
            assertTrue(r.ready(a, 1_000 + i * 100));
            r.use(a, 1_000 + i * 100);
        }
        assertFalse(r.ready(a, 2_000));
        assertFalse(r.ready(a, 15_900));
        assertTrue(r.ready(a, 16_100));
        r.use(a, 16_100);
        assertFalse(r.ready(a, 16_200));
        assertTrue(r.ready(a, 31_200));
    }

    @Test
    void theCooldownTheServerSaysCounts() {
        Loadout.Ability a = Loadout.read(List.of(KATANA), 0).soulcry();
        Recharge r = new Recharge();
        r.use(a, 0);
        assertFalse(r.ready(a, 4_000));
        assertTrue(r.ready(a, 4_100));
        r.refused(a, 4_100, 2_000);
        assertFalse(r.ready(a, 6_000));
        assertTrue(r.ready(a, 6_100));
    }
}
