package io.github.bogdanvelicu.kelpie.modules.mining;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.util.client.ChatUtil;
import io.github.bogdanvelicu.kelpie.util.client.Scheduler;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import java.util.Locale;
import net.minecraft.network.chat.Component;

/**
 * Buys a new Crystal Hollows pass when the old one is about to run out, as the player would by clicking the line Hypixel
 * shows in chat. Off unless the player switches it on: it sends a command and spends coins.
 */
public class PassRenewal extends Module {
    /** What clicking Hypixel's "Click here to purchase a new 6 hour pass" line runs. */
    static final String COMMAND = "purchasecrystallhollowspass";
    static final int PRICE = 10_000;
    /** Purchases tried for one running-out pass: at the minute's warning, and once more in the last seconds. */
    static final int MAX_TRIES = 2;
    /** The least time between two purchases tried (ticks): the warnings in the last seconds come every second. */
    static final int RETRY_TICKS = 100;

    /** What a chat line means for the pass. */
    enum Line { NONE, EXPIRING, LAST_SECONDS, BOUGHT }

    private int tries;
    private long lastTry = Long.MIN_VALUE / 2;
    private long ticks;

    public PassRenewal() {
        super("Pass Renewal", Category.MINING,
                "Buys a new 6 hour Crystal Hollows pass for 10,000 coins when yours is about to run out, as clicking "
                        + "Hypixel's line in chat does. Sends that command for you.");
    }

    /** Reads one chat line; {@code text} may still have colour codes. */
    static Line read(String text) {
        String t = HypixelUtil.strip(text).replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
        if (t.startsWith("your pass to the crystal hollows will expire in")) {
            return Line.EXPIRING;
        }
        if (t.startsWith("you have ") && t.endsWith(" remaining on your pass.")) {
            return Line.LAST_SECONDS;
        }
        if (t.startsWith("you purchased a new pass")) {
            return Line.BOUGHT;
        }
        return Line.NONE;
    }

    /**
     * Whether to buy now: the pass is running out, there is a try left, the last one was a while ago, and the purse
     * (-1 when unknown) pays for it.
     */
    static boolean shouldBuy(Line line, int tries, long sinceLastTry, double purse) {
        return (line == Line.EXPIRING || line == Line.LAST_SECONDS) && tries < MAX_TRIES && sinceLastTry >= RETRY_TICKS
                && (purse < 0 || purse >= PRICE);
    }

    @Override
    protected void onEnable() {
        tries = 0;
    }

    @Override
    public void onTick() {
        ticks++;
    }

    @Override
    protected void onChat(String text, Component raw, boolean overlay) {
        if (overlay) {
            return;
        }
        Line line = read(text);
        if (line == Line.BOUGHT) {
            tries = 0;
            return;
        }
        if (line == Line.NONE || !HypixelUtil.inArea("Crystal Hollows")) {
            return;
        }
        double purse = HypixelUtil.purse();
        if (!shouldBuy(line, tries, ticks - lastTry, purse)) {
            if (line == Line.EXPIRING && purse >= 0 && purse < PRICE) {
                ChatUtil.sendPrefixed("§cYour pass runs out soon and the purse can't pay the 10,000 coins.");
            }
            return;
        }
        tries++;
        lastTry = ticks;
        // A moment later, as a player reading the line would.
        Scheduler.after(20 + (int) (Math.random() * 30), () -> {
            if (isEnabled()) {
                ChatUtil.sendPrefixed("Buying a new Crystal Hollows pass.");
                ChatUtil.command(COMMAND);
            }
        });
    }
}
