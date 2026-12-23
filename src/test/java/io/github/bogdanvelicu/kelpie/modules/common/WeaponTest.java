package io.github.bogdanvelicu.kelpie.modules.common;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a weapon is, read from item lore as SkyBlock writes it, and which one a macro takes. */
class WeaponTest {
    private static final List<String> JUJU = List.of("Damage: +310", "Strength: +40", "Crit Chance: +10%",
            "Shot Cooldown: 0.5s", "", "Hits 3 mobs on impact.", "Can damage endermen.", "",
            "Shortbow: Instantly shoots!", "", "This item can be reforged!", " Requires Enderman Slayer 5.", "EPIC BOW");
    private static final List<String> TERMINATOR = List.of("Damage: +310", "Strength: +50", "Attack Speed: +40%",
            "Shot Cooldown: 0.5s", "", "Shoots 3 arrows at once.", "Can damage endermen.", "",
            "Ability: Salvation LEFT CLICK", "Can be cast after landing 3 hits.", "Soulflow Cost: 1", "",
            "Shortbow: Instantly shoots!", "", "a MYTHIC DUNGEON BOW a");
    private static final List<String> HYPERION = List.of("Gear Score: 615", "Damage: +260", "Strength: +150",
            "Intelligence: +350", "", "Ability: Wither Impact RIGHT CLICK", "Teleport 10 blocks ahead of you.",
            "Then implode dealing 10,000 damage to", "nearby enemies.", "Mana Cost: 300", "Cooldown: 0.15s", "",
            "LEGENDARY DUNGEON SWORD");
    private static final List<String> DRAGONS = List.of("Damage: +225", "Strength: +100", "",
            "Ability: Dragon Rage RIGHT CLICK", "All Monsters in front of you take", "12,000 damage.", "Mana Cost: 100", "",
            "LEGENDARY SWORD");

    private static Weapon read(String name, List<String> lore) {
        return Weapon.parse(3, name.toUpperCase().replace(' ', '_'), name, lore);
    }

    @Test
    void shortbowsShootOnEachClickAndSomeHurtEndermen() {
        Weapon juju = read("Juju Shortbow", JUJU);
        assertEquals(Weapon.Style.BOW, juju.style());
        assertTrue(juju.shortbow());
        assertTrue(juju.hurtsEndermen());
        assertEquals(10, juju.shotCooldown());
        Weapon terminator = read("Terminator", TERMINATOR);
        assertTrue(terminator.shortbow() && terminator.hurtsEndermen());
        assertEquals(40, terminator.attackSpeed());
    }

    @Test
    void aPlainBowIsDrawnAndDoesNotHurtEndermen() {
        Weapon bow = read("Decent Bow", List.of("Damage: +45", "", "This item can be reforged!", "UNCOMMON BOW"));
        assertEquals(Weapon.Style.BOW, bow.style());
        assertFalse(bow.shortbow());
        assertFalse(bow.hurtsEndermen());
    }

    @Test
    void shotsComeAsFastAsAttackSpeedAllows() {
        Weapon juju = read("Juju Shortbow", JUJU);
        assertEquals(9, juju.shotGap(0));
        assertEquals(4, juju.shotGap(100));
        assertEquals(4, juju.shotGap(250));
        assertEquals(85, BowAttack.attackSpeed(List.of("Stats:", " Bonus Attack Speed: ⚔85%"), 40));
        assertEquals(40, BowAttack.attackSpeed(List.of("Stats:", " Speed: ✦400"), 40));
    }

    @Test
    void aSwordWithAnAbilityIsAMagesWeaponOnlyWhenItsStatsSaySo() {
        Weapon hyperion = read("Hyperion", HYPERION);
        assertEquals(Weapon.Style.MAGE, hyperion.style());
        assertEquals(new Weapon.Ability("Wither Impact", 300, 3), hyperion.ability());
        Weapon dragons = read("Aspect of the Dragons", DRAGONS);
        assertEquals(Weapon.Style.MELEE, dragons.style());
        assertNull(dragons.ability());
        assertEquals(Weapon.Style.MAGE, read("Frozen Scythe", List.of("Damage: +80", "", "Ability: Ice Bolt RIGHT CLICK",
                "Shoots 1 Ice Bolt that deals 1,000 damage and", "Mana Cost: 50", "", "RARE SWORD")).style());
    }

    @Test
    void slayerSwordsAreSwords() {
        Weapon katana = read("Atomsplit Katana", List.of("Damage: +305", "Strength: +100", "Crit Damage: +50%",
                "Intelligence: +300", "", "Deal +300% damage to Endermen.", "Receive 12% less damage from",
                "Endermen when held.", "", "Ability: Soulcry RIGHT CLICK", "Gain +400 Ferocity against Endermen for 4s",
                "Soulflow Cost: 2", "Mana Cost: 200", "Cooldown: 4s", "", "This item can be reforged!",
                "Requires Enderman Slayer 6.", "LEGENDARY SLAYER SWORD"));
        assertNotNull(katana);
        assertEquals(Weapon.Style.MELEE, katana.style(), "Soulcry deals no damage: it is no spell");
        assertTrue(katana.hurtsEndermen());
        assertNotNull(read("Axe of the Shredded", List.of("Damage: +140", "a MYTHIC SLAYER SWORD a")));
    }

    @Test
    void toolsAndTeleportsAndRodsAreNoWeapons() {
        assertNull(read("Gemstone Gauntlet", List.of("Breaking Power 8", "Damage: +300", "LEGENDARY GAUNTLET")));
        assertNull(read("Mithril Drill", List.of("Damage: +85", "Mining Speed: +600", "RARE DRILL")));
        assertNull(read("Rod of the Sea", List.of("Damage: +150", "LEGENDARY FISHING ROD")));
        assertNull(read("Royal Pigeon", List.of("Ability: Seek the King RIGHT CLICK", "Cooldown: 5s", "LEGENDARY")));
        assertNull(read("Wand of Atonement", List.of("Ability: Huge Heal RIGHT CLICK", "LEGENDARY WAND")));
        assertNull(read("Aspect of the Void", List.of("Damage: +120", "Strength: +100", "",
                "Ability: Instant Transmission RIGHT CLICK", "Teleport 8 blocks ahead of you and", "Mana Cost: 45", "",
                "EPIC SWORD")));
        assertNull(read("Stick", List.of()));
        assertNotNull(read("Claymore", List.of("Damage: +5", "VERY SPECIAL LONGSWORD")));
    }

    @Test
    void theHeldWeaponThenTheOneLastFoughtWith() {
        Weapon bow = Weapon.parse(1, "JUJU_SHORTBOW", "Juju Shortbow", JUJU);
        Weapon sword = Weapon.parse(4, "HYPERION", "Hyperion", HYPERION);
        List<Weapon> hotbar = List.of(bow, sword);
        assertEquals(sword, WeaponChoice.choose(4, "JUJU_SHORTBOW", hotbar));
        assertEquals(bow, WeaponChoice.choose(0, "JUJU_SHORTBOW", hotbar), "a drill in hand: the one last fought with");
        assertNull(WeaponChoice.choose(0, "TERMINATOR", hotbar), "never one the player did not choose");
        assertNull(WeaponChoice.choose(0, "", hotbar));
        assertEquals(2, WeaponChoice.slotOf("B", 2, List.of("A", "B", "B")));
        assertEquals(1, WeaponChoice.slotOf("B", 0, List.of("A", "B", "B")));
        assertEquals(-1, WeaponChoice.slotOf("C", 0, List.of("A", "B", "B")));
    }
}
