package io.github.bogdanvelicu.kelpie.modules.mining.commissions;

import net.minecraft.core.BlockPos;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The Dwarven Mines areas that commissions name ("Upper Mines Titanium", "Lava Springs Mithril"): a point inside
 * each to walk to, and the sidebar areas where nothing can be mined (decorative ore in the Village, the Forge, the
 * Palace).
 */
public final class DwarvenAreas {
    /** The island these areas are on ({@link io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil#area}). */
    public static final String ISLAND = "Dwarven Mines";

    static final Map<String, BlockPos> ANCHORS = Map.of(
            "lava springs", new BlockPos(60, 197, -15),
            "cliffside veins", new BlockPos(40, 128, 40),
            "rampart's quarry", new BlockPos(-100, 150, -20),
            "upper mines", new BlockPos(-130, 174, -50),
            "royal mines", new BlockPos(130, 154, 30));

    static final Set<String> NO_MINING = Set.of("dwarven village", "the forge", "forge basin", "royal palace",
            "the lift", "dwarven tavern", "hanging court", "grand library", "barracks of heroes", "aristocrat passage",
            "palace bridge", "dwarven base camp", "the royal palace");

    /** Commission blocks count when they are within this many blocks of their area's point. */
    public static final int AREA_RADIUS = 56;

    private DwarvenAreas() {
    }

    private static String key(String area) {
        return area == null ? "" : area.trim().toLowerCase(Locale.ROOT).replace('’', '\'');
    }

    /** The point to walk to for {@code area}, or null when it is not a known commission area. */
    public static BlockPos anchor(String area) {
        return ANCHORS.get(key(area));
    }

    /** The commission area point nearest to {@code from}. */
    public static BlockPos nearestAnchor(BlockPos from) {
        BlockPos best = null;
        for (BlockPos a : ANCHORS.values()) {
            if (best == null || a.distSqr(from) < best.distSqr(from)) {
                best = a;
            }
        }
        return best;
    }

    /** The commission area whose point is {@code anchor} (lowercase, as commissions are matched), or null. */
    public static String nameOf(BlockPos anchor) {
        for (Map.Entry<String, BlockPos> e : ANCHORS.entrySet()) {
            if (e.getValue().equals(anchor)) {
                return e.getKey();
            }
        }
        return null;
    }

    /** Zones without a commission area that a Fallen Star can still crash in: a point to walk to. */
    static final Map<String, BlockPos> OTHER_ZONES = Map.of("great ice wall", new BlockPos(0, 128, 166));

    /** A point in {@code zone} (a commission area or one of {@link #OTHER_ZONES}), or null when unknown. */
    public static BlockPos zonePoint(String zone) {
        BlockPos a = anchor(zone);
        return a != null ? a : OTHER_ZONES.get(key(zone));
    }

    /** Every zone a Fallen Star has been seen to crash in (its Star Sentries are looked for there). */
    public static java.util.List<BlockPos> starZones() {
        java.util.List<BlockPos> out = new java.util.ArrayList<>(ANCHORS.values());
        out.addAll(OTHER_ZONES.values());
        return out;
    }

    /** Whether two zone names are the same zone (case and apostrophe style aside). */
    public static boolean sameZone(String a, String b) {
        return key(a).equals(key(b));
    }

    /** True for sidebar areas whose ore is decoration (cannot be mined). */
    public static boolean noMining(String subArea) {
        return NO_MINING.contains(key(subArea));
    }
}
