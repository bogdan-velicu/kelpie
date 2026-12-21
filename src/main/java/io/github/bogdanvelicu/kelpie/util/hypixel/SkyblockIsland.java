package io.github.bogdanvelicu.kelpie.util.hypixel;

import java.util.List;
import java.util.Locale;

/**
 * The islands of Hypixel SkyBlock: their id in Hypixel's own data (and in the shipped NPC list), the names the tab
 * list's "Area:" line has for them ({@link HypixelUtil#area}, the first one is shown to the player), and the
 * {@code /warp} that goes there, null where there is none for certain.
 */
public enum SkyblockIsland {
    PRIVATE_ISLAND("private_island", "home", "Private Island"),
    GARDEN("garden", "garden", "Garden"),
    HUB("hub", "hub", "Hub"),
    THE_PARK("foraging_1", "park", "The Park"),
    MOONGLADE_MARSH("foraging_2", "galatea", "Moonglade Marsh", "Galatea"),
    TORRHUS_CANYON("foraging_3", "torrhus", "Torrhus Canyon"),
    FARMING_ISLANDS("farming_1", "barn", "The Farming Islands"),
    GOLEMFORGE("mining_1", "golem", "Golemforge", "Gold Mine"),
    DEEP_CAVERNS("mining_2", "deep", "Deep Caverns"),
    DWARVEN_MINES("mining_3", "mines", "Dwarven Mines"),
    CRYSTAL_HOLLOWS("crystal_hollows", "crystals", "Crystal Hollows"),
    MINESHAFT("mineshaft", null, "Mineshaft", "Glacite Mineshafts", "Glacite Mineshaft"),
    SPIDERS_DEN("combat_1", "spider", "Spider's Den"),
    THE_END("combat_3", "end", "The End"),
    CRIMSON_ISLE("crimson_isle", "nether", "Crimson Isle"),
    KUUDRA("kuudra", null, "Kuudra", "Kuudra's Hollow"),
    DUNGEON_HUB("dungeon_hub", "dungeon_hub", "Dungeon Hub"),
    CATACOMBS("dungeon", null, "Catacombs", "Dungeon"),
    BACKWATER_BAYOU("fishing_1", "bayou", "Backwater Bayou"),
    LOTUS_ATOLL("lotus_atoll", "lotus", "Lotus Atoll"),
    JERRYS_WORKSHOP("winter", "winter", "Jerry's Workshop"),
    SAFARI("safari", null, "Safari", "Critter Safari"),
    // Going there takes more than a warp.
    RIFT("rift", null, "The Rift");

    private final String id;
    private final String warp;
    private final List<String> areas;

    SkyblockIsland(String id, String warp, String... areas) {
        this.id = id;
        this.warp = warp;
        this.areas = List.of(areas);
    }

    public String id() {
        return id;
    }

    /** The argument of {@code /warp}, or null. */
    public String warp() {
        return warp;
    }

    /** What the player calls it. */
    public String label() {
        return areas.getFirst();
    }

    /** The island an "Area:" line names, or null for one this list does not know. */
    public static SkyblockIsland of(String area) {
        String a = plain(area);
        for (SkyblockIsland i : values()) {
            for (String name : i.areas) {
                if (plain(name).equals(a)) {
                    return i;
                }
            }
        }
        return null;
    }

    /** The island of an {@link NpcPlace#island} key, or null. */
    public static SkyblockIsland byId(String key) {
        String id = NpcPlace.withoutProfile(key);
        for (SkyblockIsland i : values()) {
            if (i.id.equals(id)) {
                return i;
            }
        }
        return null;
    }

    /** Lowercase, without the "The" some places show and others leave out. */
    private static String plain(String area) {
        String a = area.trim().toLowerCase(Locale.ROOT);
        return a.startsWith("the ") ? a.substring(4) : a;
    }
}
