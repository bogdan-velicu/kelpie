package io.github.bogdanvelicu.kelpie.util.hypixel;

import io.github.bogdanvelicu.kelpie.mixin.BossHealthOverlayAccessor;
import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.event.ChatListener;
import io.github.bogdanvelicu.kelpie.util.event.WorldListener;
import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;

/**
 * The Mining Event running in this lobby (Dwarven Mines, Crystal Hollows, Glacite Mineshafts): which one, where,
 * how long it has left and how far the player has got toward its personal reward threshold.
 *
 * <p>Events run about every 20 minutes, per lobby, announced in chat 20 seconds before. Three need the player to do
 * something at a zone ({@link Kind#active}): Raffle (bring tickets to the Raffle Box), Goblin Raid (kill raiders),
 * Mithril Gourmand (bring Tasty Mithril to Don Expresso); the others are island-wide bonuses.
 *
 * <p>Read once a second from, in order of trust: the boss bar ({@code EVENT RAFFLE ACTIVE IN FAR RESERVE for 01:03},
 * {@code PASSIVE EVENT 2X POWDER RUNNING FOR 06:34}), the sidebar ({@code Event: RAFFLE}, {@code Zone: …} and the
 * progress lines), the tab list's event widget ({@code Mining Event: Raffle}, {@code Ends in: 2m 30s}); chat adds the
 * announcement and the {@code … STARTED!} / {@code … ENDED!} banners. Wording from SkyHanni's patterns (its
 * MiningEventsApi and scoreboard tests) and live captures of the events; the parsers
 * are pure and unit tested.
 */
public final class MiningEvents {
    /** The events, with the personal count that earns the higher reward (0 for passive ones). */
    public enum Kind {
        RAFFLE("RAFFLE", true, 10),
        GOBLIN_RAID("GOBLIN RAID", true, 25),
        MITHRIL_GOURMAND("MITHRIL GOURMAND", true, 10),
        DOUBLE_POWDER("2X POWDER", false, 0),
        BETTER_TOGETHER("BETTER TOGETHER", false, 0),
        GONE_WITH_THE_WIND("GONE WITH THE WIND", false, 0),
        FORTUNATE_FREEZING("FORTUNATE FREEZING", false, 0);

        /** The name as Hypixel writes it in capitals. */
        public final String title;
        /** Whether it happens at a zone and needs the player to do something there. */
        public final boolean active;
        /** Personal count (tickets, kills, Tasty Mithril) for the higher reward; 0 for passive events. */
        public final int threshold;

        Kind(String title, boolean active, int threshold) {
            this.title = title;
            this.active = active;
            this.threshold = threshold;
        }

        /** The kind with this name, in any case ("Raffle", "GOBLIN RAID", "2x Powder"); null when unknown. */
        public static Kind named(String name) {
            if (name == null) {
                return null;
            }
            // Sidebar lines carry invisible padding glyphs: compare letters, digits and spaces only.
            String n = name.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9 ]", "").trim().replaceAll("\\s+", " ");
            for (Kind k : values()) {
                if (k.title.equals(n)) {
                    return k;
                }
            }
            return null;
        }
    }

    /**
     * An event as read. {@code secondsLeft} and {@code personal} are -1 when not shown; {@code zone} is empty for a
     * passive event or when not shown; {@code remaining} is the lobby-wide counter as written ("46", "FULL", "") —
     * for the Raffle it is the ticket pool.
     */
    public record Event(Kind kind, String zone, int secondsLeft, int personal, String remaining, String source) {
        /** Whether the personal count has reached the higher reward's threshold. */
        public boolean thresholdMet() {
            return kind.threshold == 0 || personal >= kind.threshold;
        }

        @Override
        public String toString() {
            return kind.title + (zone.isEmpty() ? "" : " in " + zone)
                    + (secondsLeft >= 0 ? String.format(Locale.ROOT, ", %d:%02d left", secondsLeft / 60, secondsLeft % 60) : "")
                    + (personal >= 0 ? ", yours " + personal + (kind.threshold > 0 ? "/" + kind.threshold : "") : "")
                    + (remaining.isEmpty() ? "" : ", " + (kind == Kind.RAFFLE ? "pool " : "remaining ") + remaining)
                    + " (" + source + ")";
        }
    }

    /** An announced event: what, and when it starts ({@link Clock#now} ms). */
    public record Upcoming(Kind kind, long startsAt) {
    }

    // ---- parsers (pure: formatting already stripped) ------------------------------------------------------------

    static final Pattern BOSS_ACTIVE = Pattern.compile("^EVENT (.+?) ACTIVE IN (.+?) for (\\d+):(\\d{2})$");
    static final Pattern BOSS_PASSIVE = Pattern.compile("^PASSIVE EVENT (.+?) RUNNING FOR (\\d+):(\\d{2})$");
    static final Pattern TAB_EVENT = Pattern.compile("^Mining Event: (.+)$");
    static final Pattern TAB_ENDS = Pattern.compile("^Ends in: (?:(\\d+)h ?)?(?:(\\d+)m ?)?(?:(\\d+)s)?$");
    static final Pattern SIDE_EVENT = Pattern.compile("^Event: (.+)$");
    static final Pattern SIDE_ZONE = Pattern.compile("^Zone: (.+)$");
    static final Pattern SIDE_TICKETS = Pattern.compile("^Tickets: ([\\d,]+)(?: \\(.*\\))?$");
    static final Pattern SIDE_POOL = Pattern.compile("^Pool: ([\\d,]+)$");
    static final Pattern SIDE_KILLS = Pattern.compile("^Your kills: ([\\d,]+)");
    static final Pattern SIDE_TASTY = Pattern.compile("^Your Tasty Mithril: ([\\d,]+)");
    static final Pattern SIDE_REMAINING = Pattern.compile("^Remaining: ([\\d,]+|FULL)");
    /** "✯ A Fallen Star has crashed at  Royal Mines! Nearby ore and Powder drops are amplified!" (two spaces, live). */
    static final Pattern CHAT_FALLEN_STAR = Pattern.compile("^(?:\\S+ +)?A Fallen Star has crashed at +(.+?)!");
    /** How long a crashed star is assumed to stay where it fell (ms); Star Sentries guard it. */
    static final long FALLEN_STAR_MS = 20 * 60_000;
    private static volatile String fallenStar;
    private static volatile long fallenStarAt;

    /** The zone the last Fallen Star crashed in (announced in chat in this lobby, recently), or null. */
    public static String fallenStar() {
        String z = fallenStar;
        return z != null && Clock.now() - fallenStarAt < FALLEN_STAR_MS ? z : null;
    }

    /** "⚑ The Raffle event starts in 20 seconds!" (any symbol before "The" accepted), one line of the message. */
    static final Pattern CHAT_ANNOUNCE = Pattern.compile("^(?:\\S+ +)?The (.+?) event starts in (\\d+) seconds?!$");
    static final Pattern CHAT_BANNER = Pattern.compile("^(.+?) (STARTED|ENDED)!$");
    static final String CHAT_RAFFLE_CANCELLED = "The Raffle event was cancelled because there are not enough players on this server!";

    /** The event a boss bar names; null when it names none. */
    static Event parseBossBar(String text) {
        String t = text.trim();
        Matcher m = BOSS_ACTIVE.matcher(t);
        if (m.matches() && Kind.named(m.group(1)) != null) {
            return new Event(Kind.named(m.group(1)), title(m.group(2)), seconds(m.group(3), m.group(4)), -1, "", "boss bar");
        }
        m = BOSS_PASSIVE.matcher(t);
        if (m.matches() && Kind.named(m.group(1)) != null) {
            return new Event(Kind.named(m.group(1)), "", seconds(m.group(2), m.group(3)), -1, "", "boss bar");
        }
        return null;
    }

    /** The event the sidebar shows, with the zone and the personal and lobby counters; null when none. */
    static Event parseSidebar(List<String> lines) {
        Kind kind = null;
        String zone = "";
        int personal = -1;
        String remaining = "";
        for (String raw : lines) {
            String l = raw.trim();
            Matcher m;
            if ((m = SIDE_EVENT.matcher(l)).matches() && Kind.named(m.group(1)) != null) {
                kind = Kind.named(m.group(1));
            } else if ((m = SIDE_ZONE.matcher(l)).matches()) {
                zone = m.group(1).replaceAll("[^\\p{L}' -]", "").trim();
            } else if ((m = SIDE_TICKETS.matcher(l)).find() || (m = SIDE_KILLS.matcher(l)).find()
                    || (m = SIDE_TASTY.matcher(l)).find()) {
                personal = number(m.group(1));
            } else if ((m = SIDE_POOL.matcher(l)).matches() || (m = SIDE_REMAINING.matcher(l)).find()) {
                remaining = m.group(1).replace(",", "");
            }
        }
        return kind == null ? null : new Event(kind, zone, -1, personal, remaining, "sidebar");
    }

    /** The event the tab list's widget names, with the time left; null when none ("Not announced"). */
    static Event parseTab(List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            Matcher m = TAB_EVENT.matcher(lines.get(i).trim());
            if (!m.matches() || Kind.named(m.group(1)) == null) {
                continue;
            }
            int left = -1;
            if (i + 1 < lines.size()) {
                Matcher e = TAB_ENDS.matcher(lines.get(i + 1).trim());
                if (e.matches() && (e.group(1) != null || e.group(2) != null || e.group(3) != null)) {
                    left = (e.group(1) == null ? 0 : Integer.parseInt(e.group(1)) * 3600)
                            + (e.group(2) == null ? 0 : Integer.parseInt(e.group(2)) * 60)
                            + (e.group(3) == null ? 0 : Integer.parseInt(e.group(3)));
                }
            }
            return new Event(Kind.named(m.group(1)), "", left, -1, "", "tab list");
        }
        return null;
    }

    /** Merges the sources: kind from the first that has one; zone, time and counters from whichever shows them. */
    static Event merge(Event boss, Event side, Event tab) {
        Event first = boss != null ? boss : side != null ? side : tab;
        if (first == null) {
            return null;
        }
        Kind kind = first.kind();
        String zone = first.zone();
        int left = first.secondsLeft();
        int personal = -1;
        String remaining = "";
        List<String> from = new ArrayList<>();
        for (Event e : new Event[] {boss, side, tab}) {
            if (e == null || e.kind() != kind) {
                continue;
            }
            from.add(e.source());
            zone = zone.isEmpty() ? e.zone() : zone;
            left = left < 0 ? e.secondsLeft() : left;
            personal = personal < 0 ? e.personal() : personal;
            remaining = remaining.isEmpty() ? e.remaining() : remaining;
        }
        return new Event(kind, zone, left, personal, remaining, String.join(", ", from));
    }

    private static int seconds(String min, String sec) {
        return Integer.parseInt(min) * 60 + Integer.parseInt(sec);
    }

    private static int number(String s) {
        try {
            return Integer.parseInt(s.replace(",", ""));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** "FAR RESERVE" -> "Far Reserve", "DIVAN'S GATEWAY" -> "Divan's Gateway" (the sidebar's spelling of zones). */
    static String title(String s) {
        StringBuilder b = new StringBuilder();
        boolean start = true;
        for (char c : s.trim().toCharArray()) {
            b.append(start ? Character.toUpperCase(c) : Character.toLowerCase(c));
            start = c == ' ' || c == '-';
        }
        return b.toString();
    }

    // ---- tracking -----------------------------------------------------------------------------------------------

    /** After a {@code … ENDED!} banner the sources may lag a moment: the same event is not taken back up for this long. */
    static final long ENDED_GRACE_MS = 15_000;

    private static volatile Event current;
    private static volatile Upcoming upcoming;
    private static Kind endedKind;
    private static long endedAt;
    private static int tick;
    private static final List<Consumer<Event>> STARTED = new CopyOnWriteArrayList<>();
    private static final List<Consumer<Kind>> ENDED = new CopyOnWriteArrayList<>();

    private MiningEvents() {
    }

    /** The event running now, or null. */
    public static Event current() {
        return current;
    }

    /** The event announced to start soon (the 20-second warning), or null. */
    public static Upcoming upcoming() {
        Upcoming u = upcoming;
        return u != null && Clock.now() < u.startsAt() + 10_000 ? u : null;
    }

    /** Called when an event is first seen running (also when one is already running on joining a lobby). */
    public static void onStarted(Consumer<Event> listener) {
        STARTED.add(listener);
    }

    /** Called when the running event ends or is no longer shown. */
    public static void onEnded(Consumer<Kind> listener) {
        ENDED.add(listener);
    }

    /** Wire once (from {@code Kelpie}). */
    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (++tick % 20 == 0 && mc.player != null) {
                refresh();
            }
        });
        ChatListener.register((text, raw, overlay) -> {
            if (!overlay) {
                // One message can hold several lines: the announcement is followed by "Click here to teleport to
                // Garry and prepare!" (missed, the pattern wanted the text to end at "seconds!").
                for (String line : text.split("\n")) {
                    onChat(line.trim());
                }
            }
        });
        WorldListener.onChange(() -> {
            // Another lobby runs its own events.
            set(null);
            upcoming = null;
            fallenStar = null;
        });
    }

    static void onChat(String text) {
        Matcher star = CHAT_FALLEN_STAR.matcher(text);
        if (star.find()) {
            fallenStar = star.group(1).trim();
            fallenStarAt = Clock.now();
            DebugLog.log("mining-event", "fallen star at " + fallenStar);
            return;
        }
        Matcher m = CHAT_ANNOUNCE.matcher(text);
        if (m.matches() && Kind.named(m.group(1)) != null) {
            upcoming = new Upcoming(Kind.named(m.group(1)), Clock.now() + Integer.parseInt(m.group(2)) * 1000L);
            DebugLog.log("mining-event", "announced: " + upcoming.kind().title + " in " + m.group(2) + " s");
            return;
        }
        if (text.equals(CHAT_RAFFLE_CANCELLED)) {
            upcoming = null;
            DebugLog.log("mining-event", "raffle cancelled: not enough players");
            return;
        }
        m = CHAT_BANNER.matcher(text);
        Kind k = m.matches() ? Kind.named(m.group(1)) : null;
        if (k == null) {
            return;
        }
        if (m.group(2).equals("STARTED")) {
            upcoming = null;
            if (current == null || current.kind() != k) {
                set(new Event(k, "", -1, -1, "", "chat"));
            }
        } else {
            endedKind = k;
            endedAt = Clock.now();
            if (current != null && current.kind() == k) {
                set(null);
            }
        }
    }

    /** Reads the boss bar, sidebar and tab list now. Client thread. */
    public static void refresh() {
        Event boss = null;
        for (String name : bossBars()) {
            boss = boss != null ? boss : parseBossBar(name);
        }
        Event read = merge(boss, parseSidebar(HypixelUtil.sidebarLines()), parseTab(PlayerListUtil.tabLines()));
        if (read != null && read.kind() == endedKind && Clock.now() - endedAt < ENDED_GRACE_MS) {
            read = null;
        }
        if (read == null && current != null && current.source().equals("chat")) {
            return; // started by the banner; the boss bar and sidebar catch up within a few seconds
        }
        set(read);
    }

    private static void set(Event e) {
        Event before = current;
        current = e;
        Kind was = before == null ? null : before.kind();
        Kind now = e == null ? null : e.kind();
        if (was == now) {
            if (e != null && before != null && (e.personal() != before.personal() || !e.zone().equals(before.zone()))) {
                DebugLog.log("mining-event", e.toString());
            }
            return;
        }
        if (was != null) {
            DebugLog.log("mining-event", "ended: " + was.title);
            for (Consumer<Kind> l : ENDED) {
                l.accept(was);
            }
        }
        if (e != null) {
            DebugLog.log("mining-event", "running: " + e);
            for (Consumer<Event> l : STARTED) {
                l.accept(e);
            }
        }
    }

    /** The boss bars' text (formatting stripped). */
    static List<String> bossBars() {
        List<String> out = new ArrayList<>();
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui == null) {
            return out;
        }
        for (LerpingBossEvent e : ((BossHealthOverlayAccessor) mc.gui.hud.getBossOverlay()).kelpie$events().values()) {
            out.add(HypixelUtil.strip(e.getName().getString()));
        }
        return out;
    }

    /**
     * Bug report section: the event as read, the raw lines it was read from and, while an event runs or is announced,
     * the named things nearby (armor stand labels, NPCs, dropped items), to learn what Raffle tickets, the Raffle Box,
     * raiders and Don Expresso look like to the client.
     */
    public static List<String> reportLines(LocalPlayer p) {
        List<String> out = new ArrayList<>();
        out.add("== mining event ==");
        Event e = current;
        Upcoming u = upcoming();
        out.add("running: " + (e == null ? "none" : e));
        out.add("fallen star: " + (fallenStar() == null ? "not announced" : fallenStar()));
        out.add("announced: " + (u == null ? "none" : u.kind().title + " in " + Math.max(0, (u.startsAt() - Clock.now()) / 1000) + " s"));
        for (String b : bossBars()) {
            out.add("boss bar: " + b);
        }
        for (String l : HypixelUtil.sidebarLines()) {
            out.add("sidebar: " + l);
        }
        List<String> tab = PlayerListUtil.tabLines();
        for (int i = 0; i < tab.size(); i++) {
            if (tab.get(i).contains("Event")) {
                for (int j = i; j < Math.min(tab.size(), i + 3); j++) {
                    out.add("tab: " + tab.get(j));
                }
            }
        }
        if ((e != null || u != null) && p != null) {
            int n = 0;
            for (Entity x : p.level().getEntities(p, p.getBoundingBox().inflate(32))) {
                if (x instanceof net.minecraft.world.entity.player.Player && x.getUUID().version() == 4) {
                    continue; // a real player (Hypixel's NPCs and mobs use version-2 ids): not ours to record
                }
                String name = x instanceof ItemEntity item ? "item " + item.getItem().getHoverName().getString()
                        : EntityUtil.name(x);
                if (name == null || name.isBlank() || n++ >= 120) {
                    continue;
                }
                out.add(String.format(Locale.ROOT, "near: %s %s at %.1f %.1f %.1f", x.getType().toShortString(),
                        HypixelUtil.strip(name), x.getX(), x.getY(), x.getZ()));
            }
        }
        return out;
    }
}
