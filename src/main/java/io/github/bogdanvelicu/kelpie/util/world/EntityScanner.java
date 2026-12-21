package io.github.bogdanvelicu.kelpie.util.world;

import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.hypixel.HypixelUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Entity search with composable filters, built on {@link EntityUtil}. Skyblock names most mobs through a
 * floating armor-stand nametag above them ("[Lv250] Voidgloom Seraph 10M❤"), so besides type/name
 * filters it can match a mob <i>by its nametag</i> and map a nametag back to the mob under it.
 *
 * <pre>{@code
 * Optional<Entity> boss = EntityScanner.query()
 *         .within(30)
 *         .type(LivingEntity.class)
 *         .withNametag("Voidgloom Seraph")
 *         .nearest();
 * List<ArmorStand> tags = EntityScanner.nametags("Shiny Pig");
 * }</pre>
 *
 * <p>Queries are evaluated when you call {@link Query#list()} / {@link Query#nearest()} /
 * {@link Query#count()}, against the entities loaded right now (client thread only). Names are
 * §-stripped; text matches are case-insensitive substring matches.
 */
public final class EntityScanner {
    /** Horizontal distance (blocks) a nametag stand may be from its mob. */
    public static final double TAG_HORIZONTAL = 1.0;
    /** Height range (blocks above the mob's feet) a nametag stand may be at. */
    public static final double TAG_MIN_ABOVE = 0.0;
    public static final double TAG_MAX_ABOVE = 4.0;

    private EntityScanner() {
    }

    public static Query query() {
        return new Query();
    }

    /** Visible-name armor stands whose name contains {@code text} (case-insensitive). */
    public static List<ArmorStand> nametags(String text) {
        String needle = text.toLowerCase(Locale.ROOT);
        List<ArmorStand> out = new ArrayList<>();
        for (ArmorStand a : EntityUtil.armorStands()) {
            if (EntityUtil.displayName(a).toLowerCase(Locale.ROOT).contains(needle)) {
                out.add(a);
            }
        }
        return out;
    }

    /** The mob a nametag stand belongs to: the nearest non-stand living entity just below it. */
    public static Optional<Entity> mobFor(ArmorStand tag) {
        if (tag == null) {
            return Optional.empty();
        }
        Vec3 t = tag.position();
        Entity best = null;
        double bestD = Double.MAX_VALUE;
        for (Entity e : EntityUtil.all()) {
            if (e instanceof ArmorStand || !(e instanceof LivingEntity) || e == Minecraft.getInstance().player) {
                continue;
            }
            if (!tagSitsOn(t, e)) {
                continue;
            }
            double d = e.position().distanceToSqr(t);
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        return Optional.ofNullable(best);
    }

    /** The nametag stand floating over {@code mob}, if any. */
    public static Optional<ArmorStand> nametagOf(Entity mob) {
        if (mob == null) {
            return Optional.empty();
        }
        ArmorStand best = null;
        double bestD = Double.MAX_VALUE;
        for (ArmorStand a : EntityUtil.armorStands()) {
            if (!tagSitsOn(a.position(), mob)) {
                continue;
            }
            double d = a.position().distanceToSqr(mob.position());
            if (d < bestD) {
                bestD = d;
                best = a;
            }
        }
        return Optional.ofNullable(best);
    }

    /** Whether a nametag at {@code tag} is one of the lines floating over {@code mob}. */
    public static boolean tagSitsOn(Vec3 tag, Entity mob) {
        Vec3 m = mob.position();
        double dx = tag.x - m.x;
        double dz = tag.z - m.z;
        double dy = tag.y - m.y;
        return dx * dx + dz * dz <= TAG_HORIZONTAL * TAG_HORIZONTAL && dy >= TAG_MIN_ABOVE && dy <= TAG_MAX_ABOVE;
    }

    /** A composable entity filter. Every setter narrows the result. */
    public static final class Query {
        private final List<Predicate<Entity>> filters = new ArrayList<>();
        private double range = -1;
        private Vec3 center;
        private boolean includeSelf;

        private Query() {
        }

        /** Only entities within {@code blocks} of the player (or of {@link #around}). */
        public Query within(double blocks) {
            range = blocks;
            return this;
        }

        /** Measure range and sort order from {@code point} instead of the player. */
        public Query around(Vec3 point) {
            center = point;
            return this;
        }

        /** Only instances of {@code type} (e.g. {@code Zombie.class}, {@code LivingEntity.class}). */
        public Query type(Class<? extends Entity> type) {
            filters.add(type::isInstance);
            return this;
        }

        /** Display name (custom name when set, §-stripped) contains {@code text}, case-insensitive. */
        public Query nameContains(String text) {
            String needle = text.toLowerCase(Locale.ROOT);
            filters.add(e -> EntityUtil.displayName(e).toLowerCase(Locale.ROOT).contains(needle));
            return this;
        }

        /** Has an armor-stand nametag floating over it whose text contains {@code text}. */
        public Query withNametag(String text) {
            String needle = text.toLowerCase(Locale.ROOT);
            filters.add(e -> !(e instanceof ArmorStand) && nametagOf(e)
                    .map(a -> HypixelUtil.strip(a.getDisplayName().getString()).toLowerCase(Locale.ROOT).contains(needle))
                    .orElse(false));
            return this;
        }

        /** Alive (not removed, and health &gt; 0 for living entities). */
        public Query alive() {
            filters.add(e -> !e.isRemoved() && (!(e instanceof LivingEntity l) || l.getHealth() > 0));
            return this;
        }

        /** Any extra condition. */
        public Query where(Predicate<Entity> predicate) {
            filters.add(predicate);
            return this;
        }

        /** Include the local player (excluded by default). */
        public Query includeSelf() {
            includeSelf = true;
            return this;
        }

        /** Matches, nearest first. */
        public List<Entity> list() {
            Minecraft mc = Minecraft.getInstance();
            Vec3 c = center != null ? center : mc.player != null ? mc.player.position() : null;
            List<Entity> out = new ArrayList<>();
            if (c == null) {
                return out;
            }
            double r2 = range < 0 ? Double.MAX_VALUE : range * range;
            outer:
            for (Entity e : EntityUtil.all()) {
                if (!includeSelf && e == mc.player) {
                    continue;
                }
                if (e.position().distanceToSqr(c) > r2) {
                    continue;
                }
                for (Predicate<Entity> f : filters) {
                    if (!f.test(e)) {
                        continue outer;
                    }
                }
                out.add(e);
            }
            out.sort(Comparator.comparingDouble(e -> e.position().distanceToSqr(c)));
            return out;
        }

        public Optional<Entity> nearest() {
            List<Entity> l = list();
            return l.isEmpty() ? Optional.empty() : Optional.of(l.get(0));
        }

        public int count() {
            return list().size();
        }
    }
}
