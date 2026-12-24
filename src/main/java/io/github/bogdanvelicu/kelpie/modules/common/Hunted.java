package io.github.bogdanvelicu.kelpie.modules.common;

import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.event.ChatListener;
import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Mobs another player is hunting (weakening them with a Huntaxe, to catch and not to kill). Hypixel says so in chat when
 * somebody else hits one, without saying which: it is the mob hit last. Every {@link Engage} leaves those. Before the
 * first hit only the hunter gives it away, by the Huntaxe in their hand; {@link #hunters} is for macros that choose
 * among many mobs.
 */
public final class Hunted {
    /** Such a mob is left alone this long (ms) after the last warning. */
    static final long LEAVE_MS = 60_000;
    /** The warning comes within this (ms) of the hit. */
    static final long WARNED_MS = 2_000;
    /** A mob this close (blocks) to a hunter is likely the one being hunted. */
    static final double HUNTER_NEAR = 6;

    private static final Pattern WARNING = Pattern.compile("^(?:\\[[^]]+] )?\\w{1,16} is currently Hunting this monster\\b.*");

    /** Mobs somebody hunts, and until when (ms) they are left alone. */
    private static final Map<Entity, Long> LEAVE = new WeakHashMap<>();
    private static Entity lastHit;
    private static long lastHitAt;

    static {
        ChatListener.onText(Hunted::readChat);
    }

    private Hunted() {
    }

    static boolean warns(String text) {
        return WARNING.matcher(text).matches();
    }

    private static void readChat(String text) {
        if (lastHit != null && Clock.now() - lastHitAt <= WARNED_MS && warns(text)) {
            DebugLog.log("hunted", "somebody hunts " + EntityUtil.name(lastHit) + " at " + lastHit.blockPosition().toShortString()
                    + "; leaving it");
            LEAVE.put(lastHit, Clock.now() + LEAVE_MS);
        }
    }

    /** A macro just hit {@code mob}. */
    static void hit(Entity mob) {
        lastHit = mob;
        lastHitAt = Clock.now();
    }

    /** Whether Hypixel said that somebody else hunts {@code mob}. */
    public static boolean is(Entity mob) {
        Long until = LEAVE.get(mob);
        return until != null && until > Clock.now();
    }

    /** Where the other players with a Huntaxe in hand are. */
    public static List<Vec3> hunters() {
        return EntityUtil.players().stream()
                .filter(o -> o != Minecraft.getInstance().player && !EntityUtil.isNpcPlayer(o) && huntaxe(ItemUtil.name(o.getMainHandItem())))
                .map(Entity::position).toList();
    }

    static boolean huntaxe(String item) {
        return item.contains("Huntaxe");
    }

    /** Whether to leave {@code mob} to somebody: hunted for sure, or right beside one of the {@link #hunters}. */
    public static boolean leave(Entity mob, List<Vec3> hunters) {
        return is(mob) || hunters.stream().anyMatch(h -> h.distanceTo(mob.position()) <= HUNTER_NEAR);
    }
}
