package io.github.bogdanvelicu.kelpie.util.hypixel;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.resources.Identifier;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Current and maximum mana, read from the SkyBlock actionbar ({@code "1500/2000✎ Mana"}; Hypixel now draws the
 * icon as the font glyph U+E003). The actionbar is
 * resent about once a second, so a reading older than a few seconds means the bar is hidden or replaced
 * (then {@link #known()} is false and callers should not rely on the value).
 *
 * <p>Read in an early phase of {@code ALLOW_GAME}, ahead of every other mod: status-bar mods (Skyblocker's fancy
 * bars) consume the stats there and pass on only the location.
 */
public final class ManaTracker {
    private static final Pattern MANA = Pattern.compile("([\\d,]+)/([\\d,]+)[✎\\ue003]");
    /**
     * Overflow mana (from Soulflow), shown after the mana: {@code "120ʬ"} once, now the font glyph U+E017
     * ({@code "656/656\\uE003 §3400\\uE017"}); spent after the normal pool.
     */
    private static final Pattern OVERFLOW = Pattern.compile("([\\d,]+)[ʬ\\ue017]");
    /** Health, shown before the mana; may be above the maximum (absorption). The icon is the font glyph U+E010 now. */
    private static final Pattern HEALTH = Pattern.compile("([\\d,]+)/([\\d,]+)[❤\\ue010]");
    /** Vitality, which healing abilities take: shown last, all the time ({@code "§4125/125\\uE028"}). */
    private static final Pattern VITALITY = Pattern.compile("([\\d,]+)/([\\d,]+)\\ue028");
    private static final long STALE_MS = 3_000;
    private static volatile int overflow;
    /** Called with each reading (mana, max, overflow), on the thread that delivered the action bar. */
    private static final java.util.List<ReadingListener> LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Gets every action-bar mana reading. */
    @FunctionalInterface
    public interface ReadingListener {
        void reading(int mana, int max, int overflow);
    }

    public static void onReading(ReadingListener l) {
        LISTENERS.add(l);
    }

    private static volatile int mana = -1;
    private static volatile int max = -1;
    private static volatile int health = -1;
    private static volatile int maxHealth = -1;
    private static volatile long seenAt;
    private static volatile int vitality = -1;
    private static volatile int maxVitality = -1;
    private static volatile long vitalityAt;
    private static volatile long emptyAt;
    private static boolean installed;

    private ManaTracker() {
    }

    public static synchronized void init() {
        if (installed) {
            return;
        }
        installed = true;
        Identifier early = Identifier.fromNamespaceAndPath("kelpie", "mana_early");
        ClientReceiveMessageEvents.ALLOW_GAME.addPhaseOrdering(early, Event.DEFAULT_PHASE);
        ClientReceiveMessageEvents.ALLOW_GAME.register(early, (message, overlay) -> {
            if (overlay) {
                accept(message.getString());
            }
            return true;
        });
    }

    /** Parses one actionbar line. Public for tests. */
    public static void accept(String actionbar) {
        if (actionbar == null) {
            return;
        }
        if (actionbar.contains("NOT ENOUGH MANA")) {
            emptyAt = Clock.now();
        }
        String raw = actionbar;
        // Colour codes go first: "§3400" is overflow 400 in dark aqua, not 3400.
        actionbar = actionbar.replaceAll("§.", "");
        Matcher h = HEALTH.matcher(actionbar);
        if (h.find()) {
            health = Integer.parseInt(h.group(1).replace(",", ""));
            maxHealth = Integer.parseInt(h.group(2).replace(",", ""));
        }
        Matcher v = VITALITY.matcher(actionbar);
        if (v.find()) {
            vitality = Integer.parseInt(v.group(1).replace(",", ""));
            maxVitality = Integer.parseInt(v.group(2).replace(",", ""));
            vitalityAt = Clock.now();
        }
        Matcher m = MANA.matcher(actionbar);
        if (m.find()) {
            noteLayout(raw);
            mana = Integer.parseInt(m.group(1).replace(",", ""));
            max = Integer.parseInt(m.group(2).replace(",", ""));
            Matcher o = OVERFLOW.matcher(actionbar);
            overflow = o.find() ? Integer.parseInt(o.group(1).replace(",", "")) : 0;
            seenAt = Clock.now();
            for (ReadingListener l : LISTENERS) {
                l.reading(mana, max, overflow);
            }
        }
    }

    private static volatile String lastLayout = "";

    /**
     * Logs each new action-bar layout once (digits as #, characters outside printable ASCII as \\uXXXX), so a bug
     * report or run shows how Hypixel draws stats it does not spell out, such as overflow mana.
     */
    private static void noteLayout(String actionbar) {
        StringBuilder layout = new StringBuilder();
        StringBuilder raw = new StringBuilder();
        for (int i = 0; i < actionbar.length(); i++) {
            char c = actionbar.charAt(i);
            String e = c >= 0x20 && c < 0x7f ? String.valueOf(c) : String.format("\\u%04X", (int) c);
            raw.append(e);
            layout.append(Character.isDigit(c) ? "#" : e);
        }
        String l = layout.toString().replaceAll("#+", "#");
        if (!l.equals(lastLayout)) {
            lastLayout = l;
            io.github.bogdanvelicu.kelpie.util.client.ActionRecorder.changed("actionbar", "layout", raw.toString());
            synchronized (LAYOUTS) {
                if (LAYOUTS.size() < 20) {
                    LAYOUTS.add(raw.toString());
                }
            }
        }
    }

    /** The action-bar layouts seen this session, as {@link #noteLayout} writes them, for recordings. */
    public static java.util.List<String> layouts() {
        synchronized (LAYOUTS) {
            return new java.util.ArrayList<>(LAYOUTS);
        }
    }

    private static final java.util.Set<String> LAYOUTS = new java.util.LinkedHashSet<>();

    public static boolean known() {
        return mana >= 0 && Clock.now() - seenAt < STALE_MS;
    }

    /** Last mana reading, or -1 if none is recent. */
    public static int mana() {
        return known() ? mana : -1;
    }

    public static int max() {
        return known() ? max : -1;
    }

    /** SkyBlock health in the last action bar that showed it, however long ago; -1 before the first. */
    public static int health() {
        return health;
    }

    public static int maxHealth() {
        return maxHealth;
    }

    /** Vitality in the last reading, or -1 if none is recent. */
    public static int vitality() {
        return vitality >= 0 && Clock.now() - vitalityAt < STALE_MS ? vitality : -1;
    }

    /** The most Vitality there can be now, or -1 if no reading is recent. Beams of a Voidgloom take some of it for a while. */
    public static int maxVitality() {
        return vitality() < 0 ? -1 : maxVitality;
    }

    /** When {@link #vitality} was read ({@link Clock#now}). */
    public static long vitalityAt() {
        return vitalityAt;
    }

    /** Overflow mana in the last reading (0 when none or unknown). */
    public static int overflow() {
        return known() ? overflow : 0;
    }

    /** Whether the server said "NOT ENOUGH MANA" within the last {@code ms} milliseconds. */
    public static boolean recentlyEmpty(long ms) {
        return Clock.now() - emptyAt < ms;
    }

    /**
     * Mana that can be spent: the bar plus overflow. Abilities draw the bar first (the bar went
     * 585 to 31 with overflow at 400 throughout) and overflow once it is empty, so stopping at an empty bar left 400
     * unused. -1 when unknown.
     */
    public static int spendable() {
        int m = mana();
        return m < 0 ? -1 : m + overflow();
    }

    /**
     * Whether {@code cost} plus {@code reserve} can be paid from {@link #spendable}; true when mana is unknown (the hop
     * is verified anyway). The server's "NOT ENOUGH MANA" stops it for 2 s either way.
     */
    public static boolean canAfford(int cost, int reserve) {
        if (recentlyEmpty(2_000)) {
            return false;
        }
        int m = spendable();
        return m < 0 || m >= cost + reserve;
    }

    /** Test hook: forget the current reading. */
    public static void reset() {
        mana = -1;
        max = -1;
        health = -1;
        maxHealth = -1;
        vitality = -1;
        maxVitality = -1;
        vitalityAt = 0;
        overflow = 0;
        seenAt = 0;
        emptyAt = 0;
    }
}
