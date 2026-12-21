package io.github.bogdanvelicu.kelpie.util.hypixel;

import java.util.Locale;

/**
 * Where the player is, as far as NPC positions go.
 *
 * @param island   the key NPCs are kept under: {@link SkyblockIsland#id}, for a private island with the SkyBlock profile
 *                 after an "@" when the tab list shows it, or the area's name for an island the mod does not know yet;
 *                 "" where no known position holds, such as somebody else's island
 * @param keep     for how long what is seen here holds
 * @param personal whether this is a private island or Garden, the player's own or not: nobody can know its NPCs beforehand
 * @param pending  the server has not said yet which island this is, or whose, as just after a warp
 */
public record NpcPlace(String island, Keep keep, boolean personal, boolean pending) {
    public enum Keep {
        /** The same every time: saved. */
        SAVED,
        /** Until the player leaves this lobby; the next one is laid out differently or has other visitors. */
        LOBBY,
        /** Not at all. */
        NOTHING
    }

    public static final NpcPlace NOWHERE = new NpcPlace("", Keep.NOTHING, false, false);
    private static final NpcPlace PENDING = new NpcPlace("", Keep.NOTHING, false, true);
    private static final char PROFILE = '@';

    /**
     * @param area    {@link HypixelUtil#areaSinceChange}
     * @param dungeon {@link HypixelUtil#inDungeon}
     * @param subArea {@link HypixelUtil#subArea}
     * @param title   {@link HypixelUtil#sidebarTitle}; it has "GUEST" in it on somebody else's island or Garden
     * @param profile {@link HypixelUtil#profile}
     */
    public static NpcPlace of(String area, boolean dungeon, String subArea, String title, String profile) {
        if (dungeon) {
            return NOWHERE;
        }
        if (area.isBlank()) {
            return PENDING;
        }
        SkyblockIsland island = SkyblockIsland.of(area);
        if (island == null) {
            return new NpcPlace(area.trim().toLowerCase(Locale.ROOT), Keep.SAVED, false, false);
        }
        // Only when the sidebar is there and says so: what stands on another player's island is not on the player's own.
        boolean own = !title.isBlank() && !title.toUpperCase(Locale.ROOT).contains("GUEST");
        return switch (island) {
            case PRIVATE_ISLAND -> own && subArea.toLowerCase(Locale.ROOT).contains("your island")
                    ? new NpcPlace(privateIsland(profile), Keep.SAVED, true, false)
                    : new NpcPlace("", Keep.NOTHING, true, title.isBlank() || own && subArea.isBlank());
            case GARDEN -> own ? new NpcPlace(island.id(), Keep.LOBBY, true, false)
                    : new NpcPlace("", Keep.NOTHING, true, title.isBlank());
            case CRYSTAL_HOLLOWS -> new NpcPlace(island.id(), Keep.LOBBY, false, false);
            case CATACOMBS, KUUDRA, MINESHAFT -> NOWHERE;
            default -> new NpcPlace(island.id(), Keep.SAVED, false, false);
        };
    }

    private static String privateIsland(String profile) {
        String id = SkyblockIsland.PRIVATE_ISLAND.id();
        return profile.isBlank() ? id : id + PROFILE + profile.trim().toLowerCase(Locale.ROOT);
    }

    /** False for the private island of another profile than {@code profile}, where a warp does not lead. */
    public static boolean isCurrent(String island, String profile) {
        return SkyblockIsland.byId(island) != SkyblockIsland.PRIVATE_ISLAND || island.equals(privateIsland(profile));
    }

    /** An island key without the profile. */
    static String withoutProfile(String island) {
        int at = island.indexOf(PROFILE);
        return at < 0 ? island : island.substring(0, at);
    }

    /** Whether what is seen on {@code island} is dropped when the player leaves the lobby ({@link Keep#LOBBY}). */
    public static boolean lobbyOnly(String island) {
        return island.equals(SkyblockIsland.CRYSTAL_HOLLOWS.id()) || island.equals(SkyblockIsland.GARDEN.id());
    }

    /** What to call an island key in a message. */
    public static String label(String island) {
        SkyblockIsland i = SkyblockIsland.byId(island);
        if (i == SkyblockIsland.PRIVATE_ISLAND) {
            return "your island";
        }
        if (i == SkyblockIsland.GARDEN) {
            return "your Garden";
        }
        return i == null ? island : i.label();
    }
}
