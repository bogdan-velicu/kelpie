package io.github.bogdanvelicu.kelpie.util.hypixel;

import io.github.bogdanvelicu.kelpie.util.client.ActionRecorder;
import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.event.ServerTeleports;
import io.github.bogdanvelicu.kelpie.util.path.TeleportItem;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * What mana really costs and how fast it comes back, for whoever plays, measured as they play ({@link ManaFit}):
 * teleports and Etherwarps the server carried out, and clicks it refused ("There are blocks in the way!"), against
 * the action-bar readings around them. The lore's "Mana Cost" and Hypixel's base regen (2% of the maximum a second)
 * are the starting guesses; any gear, pet, enchant or potion shows in the measurement. One click already corrects
 * the guess; a few dozen make it exact.
 */
public final class ManaModel {
    /** Click kinds. */
    public static final int INSTANT = 0;
    public static final int ETHER = 1;
    public static final int REFUSED = 2;
    private static final String[] NAMES = {"instant transmission", "etherwarp", "refused click"};

    /** Base regen: 2% of the maximum per second. */
    static final double BASE_REGEN = 0.02;
    /** Ticks a click waits for the server's teleport or refusal. */
    private static final int ANSWER_TICKS = 20;

    private static final ManaFit FIT = new ManaFit(new double[] {45, 180, 0}, 0.02 * 100);
    private static boolean installed;
    /** Clicks sent and not answered yet, oldest first: {kind, tick}. Clicks come faster than the answers. */
    private static final java.util.ArrayDeque<long[]> PENDING = new java.util.ArrayDeque<>();
    private static int lastMax;

    private ManaModel() {
    }

    public static synchronized void init() {
        if (installed) {
            return;
        }
        installed = true;
        ManaTracker.onReading((mana, max, overflow) -> {
            synchronized (ManaModel.class) {
                if (max != lastMax && max > 0) {
                    lastMax = max;
                    FIT.priorRegen(BASE_REGEN * max);
                }
                FIT.reading(Clock.now(), mana + overflow, max);
                ActionRecorder.changed("mana", "model", summary());
            }
        });
        ServerTeleports.register(ManaModel::onTeleport);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay && message.getString().contains("There are blocks in the way")) {
                onRefused();
            }
        });
    }

    /** A right click with an item: when it is a teleport item, wait for what the server does with it. */
    public static synchronized void onUse(Player p) {
        int slot = p.getInventory().getSelectedSlot();
        var stack = p.getInventory().getItem(slot);
        TeleportItem item = TeleportItem.parse(slot, io.github.bogdanvelicu.kelpie.util.game.ItemUtil.lore(stack));
        if (item == null) {
            return;
        }
        boolean ether = p.isShiftKeyDown() && item.hasEtherwarp();
        if (ether && item.etherMana() > 0) {
            FIT.prior(ETHER, item.etherMana());
        } else if (!ether && item.instantMana() > 0) {
            FIT.prior(INSTANT, item.instantMana());
        }
        long tick = ActionRecorder.currentTick();
        // A click on a block runs useItemOn and then useItem in the same tick: count it once.
        if (!PENDING.isEmpty() && PENDING.peekLast()[1] == tick) {
            return;
        }
        PENDING.addLast(new long[] {ether ? ETHER : INSTANT, tick, FIT.readings(), Clock.now()});
    }

    /** The oldest click still waiting for its answer (older unanswered ones are dropped), or null. */
    private static long[] oldest() {
        long now = ActionRecorder.currentTick();
        while (!PENDING.isEmpty() && now - PENDING.peekFirst()[1] > ANSWER_TICKS) {
            PENDING.removeFirst();
        }
        return PENDING.pollFirst();
    }

    private static synchronized void onTeleport(Vec3 to) {
        long[] c = oldest();
        if (c != null) {
            // Counted in the window open now: the server sends the teleport and later readings in order, so a reading
            // that came before this answer does not include the click (ManaReplayTest).
            FIT.click((int) c[0], FIT.readings(), Clock.now());
        }
    }

    private static synchronized void onRefused() {
        long[] c = oldest();
        if (c != null) {
            FIT.click(REFUSED, FIT.readings(), Clock.now());
        }
    }

    /** Mana one click of {@code kind} costs (measured once seen, else the lore's figure). */
    public static synchronized double cost(int kind) {
        return FIT.cost(kind);
    }

    /** Mana regained per second below the maximum. */
    public static synchronized double regen() {
        return FIT.regen();
    }

    /** How many clicks of {@code kind} the measurement rests on. */
    public static synchronized int observed(int kind) {
        return FIT.observed(kind);
    }

    public static synchronized String summary() {
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < NAMES.length; k++) {
            sb.append(String.format(Locale.ROOT, "%s %.1f (%d seen), ", NAMES[k], FIT.cost(k), FIT.observed(k)));
        }
        return sb.append(String.format(Locale.ROOT, "regen %.2f/s", FIT.regen())).toString();
    }

    /** True while a click is waiting for its answer (for callers that pace clicks). */
    public static synchronized boolean waiting() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && !PENDING.isEmpty()
                && ActionRecorder.currentTick() - PENDING.peekLast()[1] <= ANSWER_TICKS;
    }
}
