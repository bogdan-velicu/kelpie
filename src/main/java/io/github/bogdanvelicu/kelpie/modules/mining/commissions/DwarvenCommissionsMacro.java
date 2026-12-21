package io.github.bogdanvelicu.kelpie.modules.mining.commissions;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.modules.common.MacroHud;
import io.github.bogdanvelicu.kelpie.modules.mining.MiningBlocks;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.setting.StringListSetting;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The commissions of the Dwarven Mines, on top of the shared loop ({@link CommissionMacroBase}): "&lt;zone&gt; Mithril" and
 * "&lt;zone&gt; Titanium" are mined in their zone, "Mithril Miner", "Titanium Miner" and "2x Mithril Powder Collector"
 * anywhere, and the Slayer and Puncher ones hunt their mob ({@link #mobFor}).
 *
 * <p>The player can list their own spots to mine at ({@link #parseSpot}); a zone's commission then prefers the spots
 * listed for that zone. Without a Royal Pigeon on the hotbar, commissions are claimed at the
 * nearest Emissary.
 */
public class DwarvenCommissionsMacro extends CommissionMacroBase {
    static final Pattern AREA_MITHRIL = Pattern.compile("^(.+) Mithril$");
    static final Pattern AREA_TITANIUM = Pattern.compile("^(.+) Titanium$");
    static final Pattern SPOT = Pattern.compile("^(?:(.+):)?\\s*(-?\\d+)[\\s,]+(-?\\d+)[\\s,]+(-?\\d+)$");

    private static final String SPOT_FORMAT = "x y z, or Royal Mines: x y z for that zone's commissions only.";

    private final BooleanSetting customMithrilSpots = bool("Custom Mithril Spots",
            "Mine mithril commissions at the spots you list instead of finding a vein in the zone.", false);
    private final StringListSetting mithrilSpots = strings("Mithril Spots", "Where to stand: " + SPOT_FORMAT)
            .visibleWhen(customMithrilSpots::isEnabled);
    private final BooleanSetting customTitaniumSpots = bool("Custom Titanium Spots",
            "Mine titanium commissions at the spots you list instead of finding a vein in the zone.", false);
    private final StringListSetting titaniumSpots = strings("Titanium Spots", "Where to stand: " + SPOT_FORMAT)
            .visibleWhen(customTitaniumSpots::isEnabled);

    private final BooleanSetting richestSpotFirst = bool("Richest Titanium Spot First",
            "Go to the listed spot with the most titanium around it instead of the nearest one.", true)
            .visibleWhen(customTitaniumSpots::isEnabled);

    private final NumberSetting titaniumRadius = number("Titanium Radius",
            "How many blocks away from a spot titanium still counts for Richest Titanium Spot First.", 5, 3, 15, 1)
            .visibleWhen(() -> customTitaniumSpots.isEnabled() && richestSpotFirst.isEnabled());

    private final NumberSetting blockReach = number("Block Reach", "How far away a block may be and still be mined.", 4.5, 2.0, 6.0, 0.1);

    private final BooleanSetting movement = bool("Movement", "Walk to the next ore once nothing is left in reach.", true);

    private final BooleanSetting sneakWhileMining = bool("Sneak While Mining", "Stay crouched while mining.", false);

    private final BooleanSetting avoidFreshHoles = bool("Avoid Fresh Holes",
            "Mine and stand away from where you just mined, so each vein has time to grow back.", true);

    private final BooleanSetting heatmap = bool("Mined Blocks Heatmap",
            "Mark the blocks mined in the last ten minutes, from red (just now) to blue.", false);

    private final BooleanSetting attackRareGoblins = bool("Attack Rare Goblins",
            "When a Golden or Diamond Goblin shows up nearby, go and kill it, then come back to the vein.", false);

    private final NumberSetting weaponSlot = number("Weapon Slot", "The hotbar slot of the weapon for mobs, 1 to 9.", 1, 1, 9, 1);

    private final BooleanSetting hitOnce = bool("Hit Each Mob Once",
            "Leave a mob after hitting it once and go for the next one. For weapons that kill in one hit.", false);

    private final BooleanSetting blueCheeseSwap = bool("Swap to Blue Cheese Drill",
            "Use the pickaxe ability with the Blue Cheese drill on your hotbar, then go back to your tool.", false);

    private final BooleanSetting showStatsHud = bool("Show Stats HUD", "Show the current commission, claims, blocks and time.", true);

    public DwarvenCommissionsMacro() {
        super("Dwarven Commissions Macro", Category.MINING, "Does the Dwarven Mines commissions and claims them, one after another.");
    }

    @Override
    protected boolean runsEvents() {
        return true;
    }

    @Override
    protected String island() {
        return "Dwarven Mines";
    }

    @Override
    protected List<BlockPos> emissaryRoute() {
        // No Royal Pigeon on the hotbar: walk to the nearest Emissary instead.
        var p = net.minecraft.client.Minecraft.getInstance().player;
        if (p == null || io.github.bogdanvelicu.kelpie.modules.common.MiningCommon.hotbarSlot("Royal Pigeon") >= 0) {
            return List.of();
        }
        return List.of(DwarvenEmissaries.nearest(p.blockPosition()).pos());
    }

    @Override
    protected boolean avoidFreshHoles() {
        return avoidFreshHoles.isEnabled();
    }

    @Override
    protected boolean heatmap() {
        return heatmap.isEnabled();
    }

    @Override
    protected boolean attackGoblins() {
        return attackRareGoblins.isEnabled();
    }

    @Override
    protected boolean blueCheeseSwap() {
        return blueCheeseSwap.isEnabled();
    }

    @Override
    protected double reach() {
        return blockReach.getDouble();
    }

    @Override
    protected boolean sneak() {
        return sneakWhileMining.isEnabled();
    }

    @Override
    protected boolean movement() {
        return movement.isEnabled();
    }

    @Override
    protected int weaponSlot() {
        return weaponSlot.getInt() - 1;
    }

    @Override
    protected boolean oneTap() {
        return hitOnce.isEnabled();
    }

    @Override
    protected String statsTitle() {
        return "Dwarven Commissions";
    }

    /**
     * A mining task kept inside its commission's area ("Upper Mines Titanium"): walk there first, and only mine
     * blocks near it. Without an area (Titanium Miner) it mines where it is; standing in a no-mining area (the
     * Village's ore is decoration) it goes to the nearest area instead and keeps to it.
     */
    public static Task areaTask(String n, Map<MiningBlocks.Kind, Integer> kinds, BlockPos spot, String area) {
        BlockPos anchor = area == null ? null : DwarvenAreas.anchor(area);
        if (anchor == null) {
            var p = net.minecraft.client.Minecraft.getInstance().player;
            if (p != null && DwarvenAreas.noMining(HypixelUtil.subArea())) {
                anchor = DwarvenAreas.nearestAnchor(p.blockPosition());
            }
            // Sent to the nearest area: that area is then the task's, so a vein in it is chosen on the way and mining
            // keeps inside it (one mined 20 blocks below and off the area it went to).
            return new Task(n, kinds, null, spot != null ? spot : anchor, null, spot != null ? null : anchor,
                    anchor == null ? null : DwarvenAreas.nameOf(anchor));
        }
        return new Task(n, kinds, null, spot != null ? spot : anchor, null, anchor, area);
    }

    /** The mob a slayer commission hunts, or null. */
    static String mobFor(String commission) {
        return switch (commission) {
            case "Goblin Slayer" -> "Goblin";
            case "Golden Goblin Slayer" -> "Golden Goblin";
            case "Glacite Walker Slayer" -> "Glacite Walker";
            case "Treasure Hoarder Puncher" -> "Treasure Hoarder";
            case "Star Sentry Puncher" -> "Star Sentry";
            default -> null;
        };
    }

    @Override
    protected Task taskFor(CommissionsMacro.Commission c) {
        String n = c.name();
        String mob = mobFor(n);
        if (mob != null) {
            return new Task(n, null, mob, null, null);
        }
        Matcher ti = AREA_TITANIUM.matcher(n);
        if (n.equals("Titanium Miner") || ti.matches()) {
            String area = n.equals("Titanium Miner") ? null : ti.group(1);
            Map<MiningBlocks.Kind, Integer> kinds = MiningBlocks.Target.TITANIUM.ranks(true, false);
            BlockPos spot = customTitaniumSpots.isEnabled() ? spot("Titanium Spots", titaniumSpots.get(), area, true) : null;
            if (customTitaniumSpots.isEnabled() && spot == null) {
                return null;
            }
            return areaTask(n, kinds, spot, area);
        }
        Matcher mi = AREA_MITHRIL.matcher(n);
        if (n.equals("Mithril Miner") || n.equals("2x Mithril Powder Collector") || mi.matches()) {
            String area = mi.matches() ? mi.group(1) : null;
            Map<MiningBlocks.Kind, Integer> kinds = MiningBlocks.Target.MITHRIL.ranks(true, false);
            BlockPos spot = customMithrilSpots.isEnabled() ? spot("Mithril Spots", mithrilSpots.get(), area, false) : null;
            if (customMithrilSpots.isEnabled() && spot == null) {
                return null;
            }
            return areaTask(n, kinds, spot, area);
        }
        return null;
    }

    /** A listed spot; {@code area} is null when it is for any commission. */
    record Spot(String area, BlockPos pos) {
    }

    /** Reads "x y z" or "Zone: x y z" (commas between the numbers are fine); null when it is neither. */
    static Spot parseSpot(String entry) {
        Matcher m = SPOT.matcher(entry.trim());
        if (!m.matches()) {
            return null;
        }
        String area = m.group(1) == null ? null : m.group(1).trim();
        return new Spot(area, new BlockPos(Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4))));
    }

    private BlockPos spot(String setting, List<String> entries, String area, boolean titanium) {
        List<Spot> spots = new ArrayList<>();
        for (String e : entries) {
            Spot s = parseSpot(e);
            if (s == null) {
                warnOnce("§eIgnoring \"" + e + "\" in " + setting + ": a spot is written x y z");
            } else {
                spots.add(s);
            }
        }
        if (spots.isEmpty()) {
            warnOnce("§e" + setting + " has no spots, so those commissions are left out.");
            return null;
        }
        List<Spot> pool = new ArrayList<>();
        if (area != null) {
            for (Spot s : spots) {
                if (s.area() != null && s.area().toLowerCase(Locale.ROOT).equals(area.toLowerCase(Locale.ROOT))) {
                    pool.add(s);
                }
            }
        }
        if (pool.isEmpty()) {
            pool = spots;
        }
        if (titanium && richestSpotFirst.isEnabled() && pool.size() > 1) {
            Spot best = pool.get(0);
            int most = -1;
            for (Spot s : pool) {
                int n = titaniumAround(s.pos(), titaniumRadius.getInt());
                if (n > most) {
                    most = n;
                    best = s;
                }
            }
            return best.pos();
        }
        // Nearest spot.
        var p = Minecraft.getInstance().player;
        Spot best = pool.get(0);
        for (Spot s : pool) {
            if (p != null && p.blockPosition().distSqr(s.pos()) < p.blockPosition().distSqr(best.pos())) {
                best = s;
            }
        }
        return best.pos();
    }

    /** Polished diorite (titanium) blocks within {@code r} of {@code pos} (loaded chunks only). */
    static int titaniumAround(BlockPos pos, int r) {
        Level level = Minecraft.getInstance().level;
        if (level == null) {
            return 0;
        }
        int n = 0;
        for (BlockPos q : BlockPos.betweenClosed(pos.offset(-r, -r, -r), pos.offset(r, r, r))) {
            if (level.isLoaded(q) && MiningBlocks.TITANIUM.matches(level.getBlockState(q))) {
                n++;
            }
        }
        return n;
    }

    @Override
    public HudComponent hudComponent() {
        return MacroHud.of(showStatsHud, statsTitle(), this::hudRows);
    }
}
