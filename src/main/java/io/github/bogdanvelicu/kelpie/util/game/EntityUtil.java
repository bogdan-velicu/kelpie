package io.github.bogdanvelicu.kelpie.util.game;

import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import io.github.bogdanvelicu.kelpie.util.world.EntityScanner;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * The entities loaded around the player. Everything is read from the client world ({@code ClientLevel}); all
 * methods are null-safe and return empty results when no world/player is loaded.
 *
 * <p>Note Skyblock renders most mobs and holograms as {@link ArmorStand}s with a
 * custom name, so {@link #armorStands()} + {@link #name(Entity)} is the usual way
 * to spot a named mob or nametag. Names are §-stripped.
 */
public final class EntityUtil {
    private EntityUtil() {
    }

    /** Every entity the client currently tracks (empty when no world is loaded). */
    public static List<Entity> all() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        List<Entity> out = new ArrayList<>();
        if (level == null) {
            return out;
        }
        for (Entity e : level.entitiesForRendering()) {
            out.add(e);
        }
        return out;
    }

    /** Every player in the client world (includes the local player). */
    public static List<AbstractClientPlayer> players() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? List.of() : mc.level.players();
    }

    /** All entities within {@code range} blocks of the local player. */
    public static List<Entity> inRange(double range) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return List.of();
        }
        double sqr = range * range;
        Vec3 eye = mc.player.position();
        List<Entity> out = new ArrayList<>();
        for (Entity e : all()) {
            if (e != mc.player && e.position().distanceToSqr(eye) <= sqr) {
                out.add(e);
            }
        }
        return out;
    }

    /** Entities matching {@code filter}. */
    public static List<Entity> where(Predicate<Entity> filter) {
        List<Entity> out = new ArrayList<>();
        for (Entity e : all()) {
            if (filter.test(e)) {
                out.add(e);
            }
        }
        return out;
    }

    /** Every armor stand, with or without a visible name (some NPC names sit on stands whose name is not shown). */
    public static List<ArmorStand> allArmorStands() {
        List<ArmorStand> out = new ArrayList<>();
        for (Entity e : all()) {
            if (e instanceof ArmorStand a) {
                out.add(a);
            }
        }
        return out;
    }

    /** Named Skyblock-style armor stands (holograms, mob nametags). */
    public static List<ArmorStand> armorStands() {
        List<ArmorStand> out = new ArrayList<>();
        for (Entity e : all()) {
            if (e instanceof ArmorStand a && a.isCustomNameVisible()) {
                out.add(a);
            }
        }
        return out;
    }

    /** The nearest entity matching {@code filter} to the local player, if any. */
    public static Optional<Entity> nearest(Predicate<Entity> filter) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return Optional.empty();
        }
        Vec3 eye = mc.player.position();
        return where(filter).stream()
                .min(Comparator.comparingDouble(e -> e.position().distanceToSqr(eye)));
    }

    /**
     * True for a player-model mob or NPC (Dwarven Goblins, Glacite Walkers, …): a remote player whose UUID is
     * not version 4. Hypixel spawns those with version-2 UUIDs; real players always have version-4 ones.
     */
    public static boolean isNpcPlayer(Entity e) {
        return e instanceof net.minecraft.client.player.RemotePlayer && e.getUUID().version() != 4;
    }

    /** A living thing that can be fought: no armor stand and no real player; player-model mobs count. */
    public static boolean isMob(Entity e) {
        if (!(e instanceof LivingEntity living) || e instanceof ArmorStand || e.isRemoved()) {
            return false;
        }
        return living.isAlive() && living.getHealth() > 0 && (!(e instanceof Player) || isNpcPlayer(e));
    }

    /** The entity's own name and the visible nametags floating over it, one per line. */
    public static String labels(Entity e) {
        StringBuilder out = new StringBuilder(name(e));
        for (ArmorStand tag : armorStands()) {
            if (EntityScanner.tagSitsOn(tag.position(), e)) {
                out.append('\n').append(name(tag));
            }
        }
        return out.toString();
    }

    /** The entity's (non-display) name, §-stripped. */
    public static String name(Entity e) {
        return e == null ? "" : HypixelUtil.strip(e.getName().getString());
    }

    /** The entity's display name (custom name when set), §-stripped. */
    public static String displayName(Entity e) {
        return e == null ? "" : HypixelUtil.strip(e.getDisplayName().getString());
    }

    /**
     * The mob under a Skyblock nametag: the nearest living, non-armor-stand entity (not the local player)
     * at or below the tag, within 0.6 blocks sideways and 3 blocks vertically; else the tag itself.
     */
    public static Entity bodyUnder(ArmorStand tag) {
        Minecraft mc = Minecraft.getInstance();
        Entity best = tag;
        double bestD = Double.MAX_VALUE;
        for (Entity e : mc.level.getEntities(tag, tag.getBoundingBox().inflate(0.6, 3.0, 0.6))) {
            if (e instanceof LivingEntity && !(e instanceof ArmorStand) && e != mc.player && e.getY() <= tag.getY()) {
                double d = e.distanceToSqr(tag);
                if (d < bestD) {
                    bestD = d;
                    best = e;
                }
            }
        }
        return best;
    }

    /** Whether {@code e} is an Enderman that is after somebody; whom, the client is not told. */
    public static boolean angryEnderman(Entity e) {
        //? if >=26.4 {
        return e instanceof net.minecraft.world.entity.monster.Enderman m && m.isCreepy();
        //?} else {
        /*return e instanceof net.minecraft.world.entity.monster.EnderMan m && m.isCreepy();*/
        //?}
    }

    /** The block an enderman carries (its id's path, "beacon"), or "" for none and for anything else. */
    public static String carriedBlock(Entity e) {
        //? if >=26.4 {
        net.minecraft.world.level.block.state.BlockState s =
                e instanceof net.minecraft.world.entity.monster.Enderman m ? m.getCarriedBlock() : null;
        //?} else {
        /*net.minecraft.world.level.block.state.BlockState s =
                e instanceof net.minecraft.world.entity.monster.EnderMan m ? m.getCarriedBlock() : null;*/
        //?}
        return s == null ? "" : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
    }

    /** Distance in blocks from the local player to {@code e}, or {@link Double#MAX_VALUE}. */
    public static double distance(Entity e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || e == null) {
            return Double.MAX_VALUE;
        }
        return mc.player.distanceTo(e);
    }
}
