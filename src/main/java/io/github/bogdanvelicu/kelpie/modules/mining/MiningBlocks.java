package io.github.bogdanvelicu.kelpie.modules.mining;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What the mining macros can mine: each ore as the blocks Hypixel shows it as in the Dwarven Mines, the Crystal Hollows
 * and the Glacite Tunnels, and the {@link Target}s that say which ores to mine.
 *
 * <p>Mithril comes in three tiers by block strength: 500 (gray wool, cyan terracotta), 800 (the prismarines) and 1500
 * (light blue wool); titanium (polished diorite) is 2000. Every umber and tungsten block has the same strength, 5600; the
 * {@code High} ones are those mined first. Blocks are looked up by registry id, so one table serves every Minecraft
 * version.
 */
public final class MiningBlocks {
    private MiningBlocks() {
    }

    /** An ore (or one tier of it) and the blocks it appears as. */
    public record Kind(String name, Set<Block> blocks) {
        public boolean matches(BlockState s) {
            return blocks.contains(s.getBlock());
        }
    }

    public static final Kind LOW_MITHRIL = kind("Low Mithril", "gray_wool", "cyan_terracotta");
    public static final Kind MEDIUM_MITHRIL = kind("Medium Mithril", "prismarine", "prismarine_bricks", "dark_prismarine");
    public static final Kind HIGH_MITHRIL = kind("High Mithril", "light_blue_wool");
    public static final Kind TITANIUM = kind("Titanium", "polished_diorite");

    public static final Kind GLACITE = kind("Glacite", "packed_ice");
    public static final Kind LOW_UMBER = kind("Low Umber", "terracotta", "brown_terracotta");
    public static final Kind HIGH_UMBER = kind("High Umber", "smooth_red_sandstone", "red_sandstone_slab");
    public static final Kind LOW_TUNGSTEN = kind("Low Tungsten", "infested_cobblestone");
    public static final Kind HIGH_TUNGSTEN = kind("High Tungsten", "clay");

    /** Pure ores: the storage block of each vanilla ore, plus the raw metal blocks where they are used. */
    static final List<Kind> PURE_ORES = List.of(
            kind("Coal", "coal_block"),
            kind("Copper", "raw_copper_block"),
            kind("Diamond", "diamond_block"),
            kind("Emerald", "emerald_block"),
            kind("Gold", "gold_block", "raw_gold_block"),
            kind("Iron", "iron_block", "raw_iron_block"),
            kind("Lapis", "lapis_block"),
            kind("Quartz", "quartz_block"),
            kind("Redstone", "redstone_block"));

    /** Gemstones: stained glass (the ore) and panes (the shards around it) of each gemstone's colour. */
    static final List<Kind> GEMSTONES = List.of(
            gem("Amber", "orange"),
            gem("Amethyst", "purple"),
            gem("Aquamarine", "blue"),
            gem("Citrine", "brown"),
            gem("Jade", "lime"),
            gem("Jasper", "magenta"),
            gem("Onyx", "black"),
            gem("Opal", "white"),
            gem("Peridot", "green"),
            gem("Ruby", "red"),
            gem("Sapphire", "light_blue"),
            gem("Topaz", "yellow"));

    /** What the Mining Macro's "Ore" setting offers, in the order it is shown (and saved, by index). */
    public enum Target {
        MITHRIL("Mithril"),
        /** Titanium takes the place of mithril for a while, so mithril is mined until some shows up. */
        TITANIUM("Titanium and Mithril"),
        UMBER("Umber"),
        TUNGSTEN("Tungsten"),
        UMBER_AND_TUNGSTEN("Umber and Tungsten"),
        GLACITE("Glacite"),
        PURE_ORES("Pure Ores"),
        GEMSTONES("Gemstones"),
        /** The player's own block list; it has no ores here. */
        CUSTOM("Custom");

        public final String label;

        Target(String label) {
            this.label = label;
        }

        /** Whether mithril is part of it, so that which mithril goes first matters. */
        boolean hasMithril() {
            return this == MITHRIL || this == TITANIUM;
        }

        /** Whether some of its blocks are preferred enough to mine only those. */
        boolean hasBestBlocks() {
            return this == UMBER || this == TUNGSTEN || this == UMBER_AND_TUNGSTEN;
        }

        /** Every ore of this target with its rank, the softest mithril before the harder ones. */
        public Map<Kind, Integer> ranks() {
            return ranks(false, false);
        }

        /**
         * The ores of this target with their ranks: the highest rank is mined first, 1 last.
         *
         * @param hardestFirst the hardest mithril first instead of the softest
         * @param bestOnly     only the {@code High} blocks of umber and tungsten
         */
        public Map<Kind, Integer> ranks(boolean hardestFirst, boolean bestOnly) {
            // The least wanted first; ores in one group are equally wanted.
            List<List<Kind>> groups = new ArrayList<>();
            switch (this) {
                case MITHRIL, TITANIUM -> {
                    groups.addAll(List.of(List.of(HIGH_MITHRIL), List.of(MEDIUM_MITHRIL), List.of(LOW_MITHRIL)));
                    if (hardestFirst) {
                        Collections.reverse(groups);
                    }
                    if (this == TITANIUM) {
                        groups.add(List.of(MiningBlocks.TITANIUM));
                    }
                }
                case UMBER -> groups.addAll(List.of(List.of(LOW_UMBER), List.of(HIGH_UMBER)));
                case TUNGSTEN -> groups.addAll(List.of(List.of(LOW_TUNGSTEN), List.of(HIGH_TUNGSTEN)));
                case UMBER_AND_TUNGSTEN ->
                        groups.addAll(List.of(List.of(LOW_UMBER, LOW_TUNGSTEN), List.of(HIGH_UMBER, HIGH_TUNGSTEN)));
                case GLACITE -> groups.add(List.of(MiningBlocks.GLACITE));
                case PURE_ORES -> groups.add(MiningBlocks.PURE_ORES);
                case GEMSTONES -> groups.add(MiningBlocks.GEMSTONES);
                case CUSTOM -> {
                }
            }
            if (bestOnly && hasBestBlocks()) {
                groups.removeFirst();
            }
            Map<Kind, Integer> ranks = new LinkedHashMap<>();
            for (int i = 0; i < groups.size(); i++) {
                for (Kind k : groups.get(i)) {
                    ranks.put(k, i + 1);
                }
            }
            return ranks;
        }

        static String[] labels() {
            return Arrays.stream(values()).map(t -> t.label).toArray(String[]::new);
        }
    }

    /** Only the ores of {@code ranks} named in {@code names} (case-insensitive); an empty list keeps them all. */
    static Map<Kind, Integer> named(Map<Kind, Integer> ranks, List<String> names) {
        Map<Kind, Integer> kept = new LinkedHashMap<>(ranks);
        if (!names.isEmpty()) {
            kept.keySet().removeIf(k -> names.stream().noneMatch(n -> n.trim().equalsIgnoreCase(k.name())));
        }
        return kept;
    }

    /** The gemstone kind named {@code name} (case-insensitive), or null. */
    public static Kind gemstone(String name) {
        for (Kind k : GEMSTONES) {
            if (k.name().equalsIgnoreCase(name.trim())) {
                return k;
            }
        }
        return null;
    }

    /**
     * Resolves a custom target entry ("diamond_ore", "minecraft:stone") to a block, or null when it is
     * not a block id.
     */
    static Block parseBlockId(String entry) {
        if (entry == null) {
            return null;
        }
        String s = entry.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) {
            return null;
        }
        Identifier id = s.contains(":") ? Identifier.tryParse(s) : Identifier.tryParse("minecraft:" + s);
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) {
            return null;
        }
        Block b = BuiltInRegistries.BLOCK.getValue(id);
        return b == Blocks.AIR && !s.endsWith("air") ? null : b;
    }

    /** The registry path of a block ("diamond_ore"). */
    static String idOf(Block b) {
        return BuiltInRegistries.BLOCK.getKey(b).getPath();
    }

    private static Kind gem(String name, String colour) {
        return kind(name, colour + "_stained_glass", colour + "_stained_glass_pane");
    }

    private static Kind kind(String name, String... ids) {
        Set<Block> blocks = new HashSet<>();
        for (String id : ids) {
            Block b = parseBlockId(id);
            if (b == null) {
                throw new IllegalArgumentException("no block " + id + " (" + name + ")");
            }
            blocks.add(b);
        }
        return new Kind(name, Set.copyOf(blocks));
    }
}
