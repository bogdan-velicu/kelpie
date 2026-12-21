package io.github.bogdanvelicu.kelpie.util.hypixel;

import io.github.bogdanvelicu.kelpie.util.client.ActionRecorder;
import io.github.bogdanvelicu.kelpie.util.client.Clock;
import io.github.bogdanvelicu.kelpie.util.event.ChatListener;
import io.github.bogdanvelicu.kelpie.util.event.ParticleListener;
import io.github.bogdanvelicu.kelpie.util.event.SoundListener;
import io.github.bogdanvelicu.kelpie.util.event.WorldListener;
import io.github.bogdanvelicu.kelpie.util.world.SentChunks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The treasure chests the player uncovered in the Crystal Hollows and has not opened yet, each with its
 * {@link ChestLock}. A chest is the player's when it appears near them around the time of the chat line that says so;
 * it is gone when its block is (opened, or not opened within a minute). Always on: what the server shows and plays
 * at these chests goes into bug reports whether a module uses it or not.
 */
public final class TreasureChests {
    private static final String SRC = "chest";
    static final String UNCOVERED = "You uncovered a treasure chest!";
    static final String OPENED = "CHEST LOCKPICKED";
    /** The chat line and the block arrive in either order, at most this far apart (ms). */
    private static final long PAIR_MS = 2_000;
    /** A chest farther away than this when it appears (blocks) is somebody else's. */
    private static final double MINE = 12;
    /** Particles and sounds this near to a chest (blocks) are recorded. */
    private static final double RECORD = 3;

    /** Unopened chests go after a minute (ms, with some to spare). */
    private static final long LIFETIME_MS = 65_000;

    private static final List<ChestLock> CHESTS = new ArrayList<>();
    private static BlockPos appeared;
    private static long appearedAt = -PAIR_MS;
    private static long announcedAt = -PAIR_MS;
    private static int opened;

    private TreasureChests() {
    }

    /** Called once by {@code Kelpie}. */
    public static void init() {
        ChatListener.register((text, raw, overlay) -> {
            if (!overlay) {
                text.lines().forEach(l -> onChat(l.trim()));
            }
        });
        ParticleListener.register((type, x, y, z, count) -> {
            if (CHESTS.isEmpty()) {
                return;
            }
            long now = Clock.now();
            boolean crit = type == ParticleTypes.CRIT;
            for (ChestLock c : CHESTS) {
                if (Vec3.atCenterOf(c.pos).distanceTo(new Vec3(x, y, z)) > RECORD) {
                    continue;
                }
                boolean moved = crit && c.particle(x, y, z, now);
                String at = String.format(Locale.ROOT, "%.2f %.2f %.2f", x - c.pos.getX(), y - c.pos.getY(), z - c.pos.getZ());
                String name = String.valueOf(BuiltInRegistries.PARTICLE_TYPE.getKey(type)).replace("minecraft:", "");
                if (moved) {
                    ActionRecorder.event(SRC, "new spot " + at + " x" + count);
                } else if (!crit) {
                    ActionRecorder.changed(SRC, "other particles", name); // the kind only: many come every second
                }
            }
        });
        SoundListener.register(TreasureChests::onSound);
        WorldListener.onChange(TreasureChests::reset);
    }

    private static void reset() {
        CHESTS.clear();
        appeared = null;
        appearedAt = -PAIR_MS;
        announcedAt = -PAIR_MS;
    }

    private static boolean here() {
        return HypixelUtil.inArea("Crystal Hollows");
    }

    private static void onChat(String line) {
        if (line.equals(UNCOVERED) && here()) {
            announcedAt = Clock.now();
            pair();
        } else if (line.equals(OPENED) && !CHESTS.isEmpty()) {
            opened++;
            ActionRecorder.event(SRC, "opened");
        }
    }

    /** From {@code LevelChunkMixin}, client thread: a client block changed. */
    public static void onBlockChanged(BlockPos pos, BlockState old, BlockState now) {
        boolean is = now.getBlock() instanceof ChestBlock;
        boolean was = old.getBlock() instanceof ChestBlock;
        if (is == was) {
            return;
        }
        if (was) {
            CHESTS.removeIf(c -> {
                if (!c.pos.equals(pos)) {
                    return false;
                }
                ActionRecorder.event(SRC, "gone from " + pos.toShortString() + " after " + (Clock.now() - c.since)
                        + " ms, " + c.picked() + " locks picked, " + c.restarts() + " restarts");
                return true;
            });
            return;
        }
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null && Vec3.atCenterOf(pos).distanceTo(p.position()) <= MINE && here()) {
            appeared = pos.immutable();
            appearedAt = Clock.now();
            pair();
        }
    }

    private static void pair() {
        if (appeared == null || Math.abs(appearedAt - announcedAt) > PAIR_MS) {
            return;
        }
        BlockPos pos = appeared;
        appeared = null;
        announcedAt = -PAIR_MS;
        if (CHESTS.stream().noneMatch(c -> c.pos.equals(pos))) {
            CHESTS.add(new ChestLock(pos, Clock.now()));
            var level = Minecraft.getInstance().level;
            ActionRecorder.event(SRC, "uncovered at " + pos.toShortString()
                    + (level == null ? "" : " " + level.getBlockState(pos)));
        }
    }

    private static void onSound(String id, double x, double y, double z, float volume, float pitch) {
        if (CHESTS.isEmpty()) {
            return;
        }
        LocalPlayer p = Minecraft.getInstance().player;
        Vec3 at = new Vec3(x, y, z);
        if (p == null || at.distanceTo(p.position()) > 8 && CHESTS.stream()
                .allMatch(c -> at.distanceTo(Vec3.atCenterOf(c.pos)) > RECORD)) {
            return;
        }
        boolean picked = id.equals("entity.experience_orb.pickup") && pitch == 1f;
        boolean failed = id.equals("entity.villager.no");
        if (!id.startsWith("block.stone") && !id.startsWith("entity.player")) {
            ActionRecorder.event(SRC, String.format(Locale.ROOT, "sound %s volume %.2f pitch %.3f, %.1f from the player",
                    id, volume, pitch, at.distanceTo(p.position())));
        }
        ChestLock c = lookedAt(p);
        if (c == null) {
            return; // an experience orb picked up elsewhere sounds the same
        }
        if (picked) {
            c.picked(Clock.now());
        } else if (failed) {
            c.restarted(Clock.now());
        }
    }

    /** The chest the player looks at, else null. */
    private static ChestLock lookedAt(LocalPlayer p) {
        Vec3 eye = p.getEyePosition();
        Vec3 to = eye.add(p.getViewVector(1f).scale(6));
        return CHESTS.stream().filter(c -> new net.minecraft.world.phys.AABB(c.pos).inflate(0.1).clip(eye, to).isPresent())
                .min(Comparator.comparingDouble(c -> eye.distanceToSqr(Vec3.atCenterOf(c.pos)))).orElse(null);
    }

    /** The unopened chests, oldest first. */
    public static List<ChestLock> all() {
        var level = Minecraft.getInstance().level;
        if (level != null) {
            long now = Clock.now();
            // One that went while its chunk was not loaded sends no block change.
            CHESTS.removeIf(c -> SentChunks.isLoaded(level, c.pos.getX() >> 4, c.pos.getZ() >> 4)
                    ? !(level.getBlockState(c.pos).getBlock() instanceof ChestBlock) : now - c.since > LIFETIME_MS);
        }
        return List.copyOf(CHESTS);
    }

    /** Chests opened since the game started. */
    public static int opened() {
        return opened;
    }
}
