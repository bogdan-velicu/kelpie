package io.github.bogdanvelicu.kelpie.util.event;

import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Where the player is on Skyblock: the island ({@link HypixelUtil#area}, from the tab list's "Area:" line) and the spot
 * on it ({@link HypixelUtil#subArea}, the sidebar's location line). Listeners hear each change once, on the client
 * thread at the start of the tick after the tab-list or scoreboard packet that made it, with the old and the new
 * value ("" when none is shown). Use it instead of comparing the area every tick.
 */
public final class LocationListener {
    @FunctionalInterface
    public interface Listener {
        void onChange(String from, String to);
    }

    private static final List<Listener> AREA = new CopyOnWriteArrayList<>();
    private static final List<Listener> SUB_AREA = new CopyOnWriteArrayList<>();
    private static String area = "";
    private static String subArea = "";

    private LocationListener() {
    }

    /** Island changes ("Hub" -> "Dwarven Mines"). */
    public static void onArea(Listener l) {
        AREA.add(l);
    }

    /** Spot changes on an island ("The Forge" -> "Rampart's Quarry"). */
    public static void onSubArea(Listener l) {
        SUB_AREA.add(l);
    }

    /** Called at the start of each client tick ({@code Actuation}); cheap: both reads are cached between packets. */
    public static void tick() {
        String a = HypixelUtil.area();
        if (!a.equals(area)) {
            String old = area;
            area = a;
            fire(AREA, old, a);
        }
        String s = HypixelUtil.subArea();
        if (!s.equals(subArea)) {
            String old = subArea;
            subArea = s;
            fire(SUB_AREA, old, s);
        }
    }

    private static void fire(List<Listener> ls, String from, String to) {
        for (Listener l : ls) {
            try {
                l.onChange(from, to);
            } catch (Throwable t) {
                Kelpie.LOGGER.error("Location listener failed", t);
            }
        }
    }
}
