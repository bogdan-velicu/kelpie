package io.github.bogdanvelicu.kelpie.util.hypixel;


import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hypixel / Skyblock state helpers, built on vanilla scoreboard and tab-list data.
 */
public final class HypixelUtil {
    private static final Pattern FORMAT_CODES = Pattern.compile("§.");
    private static final Pattern PURSE = Pattern.compile("(?:Purse|Piggy):\\s*([0-9.,]+)");

    private HypixelUtil() {
    }

    /** True when the player is connected to a hypixel.net server. */
    public static boolean onHypixel() {
        Minecraft mc = Minecraft.getInstance();
        ServerData server = mc.getCurrentServer();
        return server != null && server.ip != null
                && server.ip.toLowerCase().contains("hypixel.net");
    }

    /** Strip legacy §-formatting codes from a string. */
    public static String strip(String s) {
        return s == null ? "" : FORMAT_CODES.matcher(s).replaceAll("");
    }

    /**
     * The sidebar scoreboard lines (formatting stripped), as rendered text. Empty when
     * there is no sidebar objective (e.g. not in a Skyblock world).
     */
    public static List<String> sidebarLines() {
        List<String> override = sidebarOverride;
        if (override != null) {
            return new ArrayList<>(override);
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return new ArrayList<>();
        }
        Scoreboard sb = mc.level.getScoreboard();
        List<String> cached = sidebarCache;
        if (cached == null || sidebarBoard != sb) {
            cached = buildSidebar(sb);
            sidebarCache = cached;
            sidebarBoard = sb;
            subAreaCache = null;
            sidebarLowerCache = null;
        }
        return new ArrayList<>(cached);
    }

    /** The sidebar lines as last built (null after a scoreboard packet) and the scoreboard they came from. */
    private static volatile List<String> sidebarCache;
    private static volatile Scoreboard sidebarBoard;
    /** {@link #tabPlace} / {@link #subArea} as last read; null when the tab list / sidebar changed since. */
    private static volatile TabPlace tabPlaceCache;
    private static volatile String subAreaCache;

    /**
     * A scoreboard packet arrived (score, objective, display slot or team): {@link #sidebarLines} rebuilds on its next
     * read. Called from {@code ClientPacketListenerMixin}.
     */
    public static void sidebarChanged() {
        sidebarCache = null;
        subAreaCache = null;
        sidebarLowerCache = null;
    }

    /** {@link #sidebarLines} lowercased, for {@link #inZone}; cached with the lines. */
    private static volatile List<String> sidebarLowerCache;

    private static List<String> sidebarLower() {
        List<String> lines = sidebarLines(); // rebuilds (and clears the lowercased copy) when the scoreboard changed
        List<String> cached = sidebarLowerCache;
        if (cached != null && sidebarOverride == null) {
            return cached;
        }
        List<String> lower = new ArrayList<>(lines.size());
        for (String l : lines) {
            lower.add(l.toLowerCase(Locale.ROOT));
        }
        if (sidebarOverride == null) {
            sidebarLowerCache = lower;
        }
        return lower;
    }

    /** The tab list changed ({@link PlayerListUtil#invalidate}): {@link #area} is read again. */
    static void tabChanged() {
        tabPlaceCache = null;
    }

    private static final SinceChange SINCE_CHANGE = new SinceChange();

    /** Tab-list texts as they arrive, from {@code ClientPacketListenerMixin} on the client thread. */
    public static void tabReceived(List<String> texts) {
        SINCE_CHANGE.tab(texts, Minecraft.getInstance().level);
    }

    /** The sidebar's title arrived, from {@code ClientPacketListenerMixin} on the client thread. */
    public static void titleReceived() {
        SINCE_CHANGE.title(Minecraft.getInstance().level);
    }

    /**
     * The sidebar's title ("SKYBLOCK", "SKYBLOCK CO-OP"; "SKYBLOCK GUEST" on somebody else's island or Garden); empty when
     * there is none or it has not been sent since the world changed.
     */
    public static String sidebarTitle() {
        Minecraft mc = Minecraft.getInstance();
        if (!SINCE_CHANGE.titled(mc.level)) {
            return "";
        }
        Objective obj = mc.level.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
        return obj == null ? "" : strip(obj.getDisplayName().getString()).trim();
    }

    /**
     * {@link #area}, but empty until the server has sent the line since the world changed: for what must not be taken for
     * the island the player has just left. {@link #area} goes on giving the last one while the tab list shows it.
     */
    public static String areaSinceChange() {
        boolean pretended = areaOverride != null || simArea != null || PlayerListUtil.overridden();
        return pretended || SINCE_CHANGE.area(Minecraft.getInstance().level) ? area() : "";
    }

    /** Whether the tab list has a "Dungeon:" line in place of the "Area:" one. */
    public static boolean inDungeon() {
        return areaOverride == null && simArea == null && tabPlace().dungeon();
    }

    /** The SkyBlock profile's name ("Banana") if the tab list has shown it since the world changed; else empty. */
    public static String profile() {
        return PlayerListUtil.overridden() || SINCE_CHANGE.profile(Minecraft.getInstance().level) ? tabPlace().profile() : "";
    }

    private static List<String> buildSidebar(Scoreboard sb) {
        List<String> lines = new ArrayList<>();
        Objective obj = sb.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (obj == null) {
            return lines;
        }
        for (PlayerScoreEntry entry : sb.listPlayerScores(obj)) {
            if (entry.isHidden()) {
                continue;
            }
            PlayerTeam team = sb.getPlayersTeam(entry.owner());
            Component composed = PlayerTeam.formatNameForTeam(team, entry.ownerName());
            String text = strip(composed.getString()).trim();
            if (!text.isEmpty()) {
                lines.add(text);
            }
        }
        return List.copyOf(lines);
    }

    /**
     * The Skyblock island name from the tab-list "Area: &lt;island&gt;" (or "Dungeon: &lt;name&gt;")
     * widget, e.g. "Dwarven Mines", "Crimson Isle"; empty when not shown.
     */
    public static String area() {
        if (areaOverride != null) {
            return areaOverride;
        }
        if (simArea != null) {
            return simArea;
        }
        return tabPlace().area();
    }

    /** What the tab list says about where the player is; "" for what it does not show. */
    private record TabPlace(String area, boolean dungeon, String profile) {
    }

    static final String PROFILE_LINE = "Profile:";
    private static final Pattern PROFILE = Pattern.compile("^" + PROFILE_LINE + "\\s*([A-Za-z]+)");

    static boolean isAreaLine(String line) {
        return line.startsWith("Area:") || line.startsWith("Dungeon:");
    }

    private static TabPlace tabPlace() {
        List<String> tab = PlayerListUtil.tabLines(); // rebuilds (and clears the cache) when the list or the connection changed
        TabPlace cached = tabPlaceCache;
        if (cached != null) {
            return cached;
        }
        String area = null;
        boolean dungeon = false;
        String profile = "";
        for (String line : tab) {
            String t = strip(line).trim();
            Matcher m = PROFILE.matcher(t);
            if (area == null && isAreaLine(t)) {
                area = t.substring(t.indexOf(':') + 1).trim();
                dungeon = t.startsWith("Dungeon:");
            } else if (profile.isEmpty() && m.find()) {
                profile = m.group(1);
            }
        }
        TabPlace found = new TabPlace(area == null ? "" : area, dungeon, profile);
        tabPlaceCache = found;
        return found;
    }

    private static volatile String areaOverride;
    private static volatile List<String> sidebarOverride;

    /**
     * Test seam (client gametest only): forces {@link #sidebarLines()} to return {@code lines} (already
     * stripped) until cleared with {@code null}. Never called by modules.
     */
    public static void overrideSidebarForTest(List<String> lines) {
        sidebarOverride = lines == null ? null : List.copyOf(lines);
        sidebarChanged();
    }

    /**
     * Test seam (client gametest only): forces {@link #area()} to return {@code area} until
     * cleared with {@code null}. Never called by modules.
     */
    public static void overrideAreaForTest(String area) {
        areaOverride = area;
    }

    /**
     * True when a sidebar line (normally the "⏣ zone" location line) contains one of {@code zones},
     * case-insensitive. A sub-area set by {@link #simulateLocation} counts as such a line.
     */
    public static boolean inZone(String... zones) {
        for (String zone : zones) {
            String z = zone.toLowerCase(Locale.ROOT);
            String sim = simSubArea;
            if (sim != null && sim.toLowerCase(Locale.ROOT).contains(z)) {
                return true;
            }
            for (String line : sidebarLower()) {
                if (line.contains(z)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** True while a gametest simulates the location with {@link #simulateLocation}. */
    public static boolean simulating() {
        return simArea != null || simSubArea != null;
    }

    /** True when {@link #area()} equals {@code name} (case-insensitive). */
    public static boolean inArea(String name) {
        return area().equalsIgnoreCase(name);
    }

    /** The Skyblock purse/coin balance read from the sidebar, or -1 when not found. */
    public static double purse() {
        for (String line : sidebarLines()) {
            Matcher m = PURSE.matcher(line);
            if (m.find()) {
                try {
                    return Double.parseDouble(m.group(1).replace(",", ""));
                } catch (NumberFormatException ignored) {
                    return -1;
                }
            }
        }
        return -1;
    }

    /**
     * Whether a Booster Cookie buff is active. Hypixel surfaces this in the tab-list
     * ("Cookie Buff: &lt;time&gt;"); absence of that entry means no active cookie. Scans the tab-list entries'
     * display names.
     */
    public static boolean boosterCookieActive() {
        for (PlayerInfo info : PlayerListUtil.infos()) {
            Component display = info.getTabListDisplayName();
            if (display == null) {
                continue;
            }
            String text = strip(display.getString());
            if (text.contains("Cookie Buff") && !text.contains("Not Active")) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ sub-area + test seam

    /** The sidebar's location-line marker glyph (resource-pack icon; replaced "⏣"). */
    public static final String LOCATION_GLYPH = "\ue067";

    private static String simArea;
    private static String simSubArea;

    /**
     * The sidebar location line ("⏣ Lava Maze", "ф Mirrorverse", or with the resource-pack marker glyph
     * {@code \ue067} that Hypixel shows today) without its marker, e.g.
     * "Mirrorverse", "The Mountaintop", "Dojo Arena"; empty when none is shown.
     */
    public static String subArea() {
        if (simSubArea != null) {
            return simSubArea;
        }
        List<String> lines = sidebarLines(); // rebuilds (and clears subAreaCache) when the scoreboard changed
        String cached = subAreaCache;
        if (cached != null && sidebarOverride == null) {
            return cached;
        }
        String found = "";
        for (String line : lines) {
            String t = line.trim();
            if (t.startsWith("⏣") || t.startsWith("ф") || t.startsWith(LOCATION_GLYPH)) {
                found = t.substring(1).trim();
                break;
            }
        }
        subAreaCache = sidebarOverride == null ? found : null;
        return found;
    }

    /**
     * Gametest-only seam: pretend to stand on {@code area} (as {@link #area()}) in {@code subArea} (as
     * {@link #subArea()}); {@code null}s end the simulation. Never called by the mod itself.
     */
    public static void simulateLocation(String area, String subArea) {
        simArea = area;
        simSubArea = subArea;
    }
}
