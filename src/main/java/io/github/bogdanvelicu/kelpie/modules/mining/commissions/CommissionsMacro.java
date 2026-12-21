package io.github.bogdanvelicu.kelpie.modules.mining.commissions;

import io.github.bogdanvelicu.kelpie.util.path.PathSettings;
import io.github.bogdanvelicu.kelpie.modules.common.TravelMode;
import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.module.ModuleManager;
import io.github.bogdanvelicu.kelpie.modules.common.MacroHud;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.ModeSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.util.client.ChatUtil;
import io.github.bogdanvelicu.kelpie.util.hud.HudComponent;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.PlayerListUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The one to switch on: it starts the {@link DwarvenCommissionsMacro}, unless the commissions are those of the Glacite
 * Tunnels, and stops it again when switched off. It also holds the settings that do not depend on the area, and
 * {@link #parseTab} reads the commissions.
 */
public class CommissionsMacro extends Module {

    /** One commission from the tab list: name, raw progress text, fraction 0..1, done. */
    public record Commission(String name, String progressText, double fraction, boolean done) {
    }

    private final BooleanSetting rodBeforeClaim = bool("Cast Rod Before Claiming",
            "Cast the fishing rod on your hotbar just before using the Royal Pigeon, for gear that works off a rod swap.", false);

    private final NumberSetting rodDelay = number("Rod Delay",
            "Ticks to wait after casting the rod before switching to the Royal Pigeon (20 ticks = 1s). "
                    + "Raise it if your gear needs longer to react to the rod.", 5, 0, 40, 1)
            .visibleWhen(rodBeforeClaim::isEnabled);

    private final BooleanSetting usePickaxeAbility = bool("Use Pickaxe Ability",
            "Use your pickaxe ability each time it is ready while mining for a commission.", true);

    private final NumberSetting pickobulusMinOre = number("Pickobulus Min Ore",
            "Throw Pickobulus only with this much ore within 6 blocks.", 30, 5, 64, 1)
            .visibleWhen(usePickaxeAbility::isEnabled);

    private final ModeSetting travelMode = mode("Travel Mode",
            "How the macro travels between spots. Walk: on foot. AOTV: Direct: clicks Instant Transmission straight "
                    + "toward the destination through open air, re-aimed from wherever each click lands, and walks only "
                    + "where no click gets on and the last few blocks. AOTV: Ground Route: walks the route and teleports "
                    + "along it. AOTV: Aerial (planned flights): the older planner, flying the route's planned chains.",
            new String[]{TravelMode.WALK, TravelMode.DIRECT, TravelMode.GROUND, TravelMode.AERIAL}, 1);

    private final NumberSetting manaReserve = number("Mana Reserve",
            "Mana a teleport must leave behind; below it the macro walks.", 0, 0, 2000, 10)
            .visibleWhen(() -> TravelMode.teleports(travelMode.getSelected()));

    private final BooleanSetting showStatsHud = bool("Show Stats HUD", "List your commissions and their progress while no macro runs.", true);

    private final BooleanSetting joinRaffle = bool("Join Raffle",
            "When a Raffle starts in the Dwarven Mines, stop the commission, collect Raffle Tickets around the zone and "
                    + "hand them in at the Raffle Box (10 earn the reward, more are more chances), then carry on.", true);

    private Module launched;

    public CommissionsMacro() {
        super("Commissions Macro", Category.MINING,
                "Does your mining commissions in the Dwarven Mines. Travel, pickaxe ability and Raffle are set here.");
    }

    // ------------------------------------------------------------------ shared config

    public boolean rodBeforeClaim() {
        return rodBeforeClaim.isEnabled();
    }

    public int rodDelayTicks() {
        return rodDelay.getInt();
    }

    public boolean usePickaxeAbility() {
        return usePickaxeAbility.isEnabled();
    }

    public int pickobulusMinOre() {
        return pickobulusMinOre.getInt();
    }

    /** The movement rules of the chosen Travel Mode. */
    PathSettings travel() {
        return TravelMode.settings(travelMode.getSelected(), manaReserve.getInt());
    }

    /** Whether the Dwarven macro joins a Raffle (see {@code RaffleRun}). */
    public boolean joinRaffle() {
        return joinRaffle.isEnabled();
    }

    // ------------------------------------------------------------------ tab reader

    /** The commissions in the tab list now. */
    public static List<Commission> parseTab() {
        return parseTab(PlayerListUtil.tabLines());
    }

    /** Parses the "Commissions:" tab widget: the "Name: 45%" / "Name: DONE" lines below the header. */
    public static List<Commission> parseTab(List<String> lines) {
        List<Commission> out = new ArrayList<>();
        boolean in = false;
        for (String raw : lines) {
            String t = HypixelUtil.strip(raw).trim();
            if (!in) {
                in = t.equals("Commissions:");
                continue;
            }
            int colon = t.lastIndexOf(':');
            if (t.isEmpty() || colon <= 0 || colon == t.length() - 1) {
                break; // next widget header or blank line
            }
            String name = t.substring(0, colon).trim();
            String val = t.substring(colon + 1).trim();
            if (val.equalsIgnoreCase("DONE")) {
                out.add(new Commission(name, "DONE", 1.0, true));
            } else if (val.endsWith("%")) {
                try {
                    double f = Double.parseDouble(val.substring(0, val.length() - 1).trim()) / 100.0;
                    out.add(new Commission(name, val, Math.min(1.0, f), f >= 1.0));
                } catch (NumberFormatException e) {
                    break;
                }
            } else {
                break;
            }
        }
        return out;
    }

    /**
     * A commission only the Glacite Tunnels offer (collectors, mineshafts, corpses, scrap). Glacite Walker Slayer
     * is not one: it is a regular Dwarven commission (Great Ice Wall).
     */
    static boolean isGlaciteCommission(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return (n.endsWith("collector") && !n.contains("powder")) || n.contains("mineshaft")
                || n.contains("corpse") || n.contains("scrap");
    }

    /** Commissions that only progress during a Dwarven event (Goblin Raid, Raffle, 2x Powder). */
    public static boolean isEventCommission(String name) {
        return eventOf(name) != null;
    }

    /**
     * The Mining Event a commission only progresses during, or null for an ordinary one: "Goblin Raid (Slayer)" the
     * Goblin Raid, "Lucky Raffle" the Raffle, "2x Mithril Powder Collector" 2X Powder (mithril mined while it runs).
     */
    public static io.github.bogdanvelicu.kelpie.util.hypixel.MiningEvents.Kind eventOf(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.startsWith("goblin raid")) {
            return io.github.bogdanvelicu.kelpie.util.hypixel.MiningEvents.Kind.GOBLIN_RAID;
        }
        if (n.endsWith("raffle")) {
            return io.github.bogdanvelicu.kelpie.util.hypixel.MiningEvents.Kind.RAFFLE;
        }
        if (n.startsWith("2x") && n.contains("powder")) {
            return io.github.bogdanvelicu.kelpie.util.hypixel.MiningEvents.Kind.DOUBLE_POWDER;
        }
        return null;
    }

    /** True in the Glacite Tunnels (by sidebar zone). */
    static boolean inGlaciteTunnels() {
        String z = HypixelUtil.subArea();
        return z.contains("Glacite Tunnels") || z.contains("Base Camp") || z.contains("Glacite Lake")
                || z.contains("Fossil Research");
    }

    // ------------------------------------------------------------------ launcher

    @Override
    public boolean hasControl() {
        return isEnabled();
    }

    @Override
    protected void onEnable() {
        List<Commission> list = parseTab();
        if (list.isEmpty()) {
            ChatUtil.sendPrefixed("§cThe tab list shows no commissions. Turn their widget on with /widget.");
            setEnabled(false);
            return;
        }
        if (inGlaciteTunnels() || list.stream().anyMatch(c -> isGlaciteCommission(c.name()))) {
            ChatUtil.sendPrefixed("§cThese are the Glacite Tunnels' commissions, which it can't do yet.");
            setEnabled(false);
            return;
        }
        Module m = ModuleManager.get(DwarvenCommissionsMacro.class);
        launched = m;
        if (m != null) {
            m.setEnabled(true);
            if (!m.isEnabled()) {
                launched = null;
                setEnabled(false);
            }
        }
    }

    @Override
    protected void onDisable() {
        if (launched != null && launched.isEnabled()) {
            launched.setEnabled(false);
        }
        launched = null;
    }

    @Override
    public void onTick() {
        if (launched != null && !launched.isEnabled()) {
            launched = null;
            setEnabled(false);
        }
    }

    /** The macro this launcher started (gametest view). */
    public Module launched() {
        return launched;
    }

    @Override
    public HudComponent hudComponent() {
        HudComponent inner = MacroHud.of(showStatsHud, "Commissions", () -> {
            List<MacroHud.Row> rows = new ArrayList<>();
            for (Commission c : parseTab()) {
                rows.add(new MacroHud.Row(c.name(), c.progressText()));
            }
            if (rows.isEmpty()) {
                rows.add(new MacroHud.Row("Tab list", "no commissions"));
            }
            return rows;
        });
        // The launched macro draws its own panel; this one only shows while nothing runs.
        return new HudComponent() {
            @Override
            public boolean visible() {
                return inner.visible() && launched == null;
            }

            @Override
            public void render(io.github.bogdanvelicu.kelpie.util.hud.HudCanvas c) {
                inner.render(c);
            }
        };
    }
}
