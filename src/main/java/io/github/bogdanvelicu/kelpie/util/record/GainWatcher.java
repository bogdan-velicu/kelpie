package io.github.bogdanvelicu.kelpie.util.record;

import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.world.item.ItemStack;

/**
 * Tells listeners which items the player gains: more of an item in the inventory than a moment ago (by SkyBlock id),
 * and the items Hypixel's sack message lists (by name; negative counts came out of the sacks). While a menu is open
 * items move without being gained, so the inventory starts afresh after it. Client thread.
 */
public final class GainWatcher {
    /** {@code byName}: {@code item} is a display name from the sack message, else an item id. */
    public interface Listener {
        void gained(String item, int count, boolean byName);
    }

    static final int LOOK_EVERY = 5;
    private static final List<Listener> LISTENERS = new ArrayList<>();
    private static Map<String, Integer> last;
    private static int ticks;

    private GainWatcher() {
    }

    public static void init() {
        ClientReceiveMessageEvents.GAME.register(GainWatcher::message);
        // Another mod may hide the sack message from chat; the items are gained all the same.
        ClientReceiveMessageEvents.GAME_CANCELED.register(GainWatcher::message);
    }

    public static void listen(Listener l) {
        LISTENERS.add(l);
    }

    /** End of every client tick. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.gui.screen() != null) {
            last = null;
            return;
        }
        if (++ticks % LOOK_EVERY != 0) {
            return;
        }
        Map<String, Integer> now = inventory(p);
        if (last != null) {
            gained(last, now).forEach((id, n) -> LISTENERS.forEach(l -> l.gained(id, n, false)));
        }
        last = now;
    }

    /** Items there are more of in {@code after} than in {@code before}, and how many more. */
    public static Map<String, Integer> gained(Map<String, Integer> before, Map<String, Integer> after) {
        Map<String, Integer> out = new java.util.TreeMap<>();
        after.forEach((id, n) -> {
            int more = n - before.getOrDefault(id, 0);
            if (more > 0) {
                out.put(id, more);
            }
        });
        return out;
    }

    /** The inventory, SkyBlock id (else the Minecraft id) to count. */
    public static Map<String, Integer> inventory(LocalPlayer p) {
        Map<String, Integer> out = new HashMap<>();
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (!s.isEmpty()) {
                String id = ItemUtil.skyblockId(s);
                out.merge(id.isEmpty() ? BuiltInRegistries.ITEM.getKey(s.getItem()).toString() : id, s.getCount(), Integer::sum);
            }
        }
        return out;
    }

    /** The items of a sack message, by name; null when {@code message} is not one. */
    public static Map<String, Integer> sackItems(Component message) {
        if (!SackMessage.matches(HypixelUtil.strip(message.getString()))) {
            return null;
        }
        Set<String> hover = new LinkedHashSet<>(); // several parts of the line carry the same text
        hoverTexts(message, hover);
        return SackMessage.items(hover);
    }

    private static void hoverTexts(Component c, Set<String> out) {
        if (c.getStyle().getHoverEvent() instanceof HoverEvent.ShowText h) {
            out.add(HypixelUtil.strip(h.value().getString()));
        }
        for (Component s : c.getSiblings()) {
            hoverTexts(s, out);
        }
    }

    private static void message(Component message, boolean overlay) {
        if (overlay || LISTENERS.isEmpty()) {
            return;
        }
        Map<String, Integer> items = sackItems(message);
        if (items != null) {
            items.forEach((name, n) -> LISTENERS.forEach(l -> l.gained(name, n, true)));
        }
    }
}
