package io.github.bogdanvelicu.kelpie.modules.mining;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.modules.common.MiningCommon;
import io.github.bogdanvelicu.kelpie.util.client.Scheduler;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;

import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pickaxe-ability tracking and use, shared by the Mining Macro and the commission macros. A new run assumes the
 * ability is ready (a click while it is on cooldown gets the cooldown message, which clears it again); after that
 * "&lt;ability&gt; is now available!" for a pickaxe ability makes it ready and "You used your … Pickaxe Ability!"
 * or a cooldown message clears it. The ability's name is known once one of those lines has been seen.
 *
 * <p>Fallbacks, in case the "now available" line never arrives (another mod hides it, a lobby swap): a cooldown
 * message's "for 23s" makes it ready when that runs out, and {@link #PROBE_MS} after a use with no news it counts as
 * ready again; trying it then either works or brings the cooldown message with the exact time left.
 */
public final class PickaxeAbility {
    /** Pickaxe abilities, as named in the "is now available!" line. */
    static final Set<String> NAMES = Set.of("Mining Speed Boost", "Pickobulus", "Maniac Miner", "Vein Seeker",
            "Gemstone Infusion", "Sheer Force", "Anomalous Desire", "Hazardous Miner");
    static final Pattern USED = Pattern.compile("^You used your (.+) Pickaxe Ability!$");
    static final Pattern COOLDOWN = Pattern.compile("on cooldown for (\\d+(?:\\.\\d+)?)s");
    /** Longest pickaxe-ability cooldown worth waiting for news before trying again. */
    static final long PROBE_MS = 125_000;

    private final Module owner;
    private boolean ready;
    /** When the ability is due back without a chat line (0 = unknown). */
    private long readyAt;
    private String name = "";
    private boolean swapping;
    /** Bumped every run so swap callbacks scheduled in an earlier run do nothing. */
    private int run;

    public PickaxeAbility(Module owner) {
        this.owner = owner;
    }

    /** Start of a run: assume ready, name unknown. */
    public void reset() {
        ready = true;
        readyAt = 0;
        name = "";
        swapping = false;
        run++;
    }

    public void onChat(String text) {
        String t = text.trim();
        String r = MiningCommon.abilityReady(t);
        if (r != null) {
            if (NAMES.contains(r.trim())) {
                ready = true;
                readyAt = 0;
                name = r.trim();
            }
            return;
        }
        Matcher m = USED.matcher(t);
        if (m.matches()) {
            name = m.group(1).trim();
        }
        if (MiningCommon.abilityUsed(t)) {
            ready = false;
            Matcher c = COOLDOWN.matcher(t);
            readyAt = now() + (c.find() ? (long) (Double.parseDouble(c.group(1)) * 1000) + 300 : PROBE_MS);
        }
    }

    public boolean ready() {
        if (!ready && readyAt > 0 && now() >= readyAt) {
            ready = true;
            readyAt = 0;
        }
        return ready;
    }

    /** Milliseconds until the ability is due back without news, or 0 when ready / unknown. */
    public long msLeft() {
        return ready || readyAt == 0 ? 0 : Math.max(0, readyAt - now());
    }

    /** Test clock offset. */
    static long clockOffset;

    /** Tests: pretend {@code ms} more milliseconds have passed (0 resets). */
    public static void shiftClockForTest(long ms) {
        clockOffset = ms == 0 ? 0 : clockOffset + ms;
    }

    private static long now() {
        return Clock.now() + clockOffset;
    }

    /** The ability's name, or "" while not known yet. */
    public String name() {
        return name;
    }

    /** True when the ability is {@code ability}, or its name is not known yet. */
    public boolean mayBe(String ability) {
        return name.isEmpty() || name.contains(ability);
    }

    /** True while a hotbar swap is in progress (callers must not re-select their tool). */
    public boolean swapping() {
        return swapping;
    }

    /** Uses the ability: from a Blue Cheese drill on the hotbar when asked and present, else with the held tool. */
    public void use(int toolSlot, boolean blueCheese) {
        int cheese = blueCheese ? MiningCommon.hotbarSlot("Blue Cheese") : -1;
        if (cheese >= 0 && cheese != toolSlot) {
            swapThenClick(cheese, toolSlot);
        } else {
            InputManager.rightClick(owner);
        }
        ready = false;
        readyAt = now() + PROBE_MS;
    }

    /** Selects {@code slot}, right-clicks a tick later, then selects {@code back}; skipped once the owner stops. */
    public void swapThenClick(int slot, int back) {
        int thisRun = run;
        swapping = true;
        InputManager.selectHotbar(slot);
        Scheduler.after(1, () -> {
            if (run != thisRun) {
                return;
            }
            if (!owner.isEnabled()) {
                swapping = false;
                return;
            }
            InputManager.rightClick(owner);
            Scheduler.after(2, () -> {
                if (run != thisRun) {
                    return;
                }
                swapping = false;
                if (owner.isEnabled()) {
                    InputManager.selectHotbar(back);
                }
            });
        });
    }
}
