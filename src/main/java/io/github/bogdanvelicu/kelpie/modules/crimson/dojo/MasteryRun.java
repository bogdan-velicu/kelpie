package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.game.WorldUtil;
import io.github.bogdanvelicu.kelpie.util.input.InputKey;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Mastery: the bow is kept drawn, and each wool block is shot as shortly before its countdown ends as is safe. */
final class MasteryRun implements DojoRun {
    private static final float TURN = 30f;
    /** Ticks of drawing for a full shot, and one or two spare: the server counts them itself. */
    private static final int FULL_DRAW = 22;
    /** Ticks the bow is let go for between two shots. */
    private static final int LET_GO = 2;
    /** A block that was shot at is left alone this long (ticks). */
    private static final int SHOT = 40;
    /** The wool is within this many blocks of its countdown, up, down and sideways. */
    private static final int WOOL_UP = 4;
    private static final int WOOL_SIDE = 1;
    /** Off by at most this much (blocks) at the target still hits it. */
    private static final double HIT = 0.35;

    /** A countdown as last shown, and when it changed. */
    private record Shown(int ms, int tick, Vec3 wool) {
    }

    private final Map<Integer, Shown> shown = new HashMap<>();
    private final Map<Integer, Integer> shot = new HashMap<>();
    private int letGo;
    private int shots;
    private boolean toldNoBow;

    @Override
    public void tick(Arena a) {
        int bow = Foes.slotOf(a.hotbar(), "bow");
        if (bow < 0) {
            a.status = "No bow in the hotbar";
            if (!toldNoBow) {
                a.log("no bow in the hotbar: " + a.hotbar());
                toldNoBow = true;
            }
            return;
        }
        boolean inHand = a.select(bow);
        a.goTo(a.middle, 2);
        shot.values().removeIf(t -> a.ticks - t > SHOT);
        Vec3 eye = a.player.getEyePosition();
        Map<Integer, BowShot> ways = new HashMap<>();
        List<Marks.Mark> marks = marks(a, eye, ways);
        a.sees(!shown.isEmpty(), "targets with a countdown");
        int drawn = a.player.isUsingItem() ? a.player.getTicksUsingItem() : 0;
        Marks.Mark mark = Marks.pick(marks, Math.max(0, FULL_DRAW - drawn) * 50.0);
        boolean release = false;
        if (mark != null) {
            BowShot way = ways.get(mark.id());
            a.aim(way.yaw(), way.pitch(), TURN);
            Vec3 wool = shown.get(mark.id()).wool;
            double steady = Math.toDegrees(Math.atan2(HIT, wool.distanceTo(eye)));
            release = drawn >= FULL_DRAW && Marks.due(mark, marks)
                    && Rotation.player().distanceTo(new Rotation(way.yaw(), way.pitch())) < steady;
            if (release) {
                shot.put(mark.id(), a.ticks);
                shots++;
                letGo = LET_GO;
                a.log("shot at " + BlockPos.containing(wool).toShortString() + " with " + Math.round(mark.leftMs()) + " ms left, "
                        + Math.round(mark.shotMs()) + " ms to get there");
            }
        }
        a.status = "Shots: " + shots;
        InputManager.set(a.owner, InputKey.USE, inHand && !release && letGo == 0);
        if (letGo > 0) {
            letGo--;
        }
    }

    private List<Marks.Mark> marks(Arena a, Vec3 eye, Map<Integer, BowShot> ways) {
        List<Marks.Mark> out = new ArrayList<>();
        Map<Integer, Shown> now = new HashMap<>();
        for (ArmorStand s : EntityUtil.allArmorStands()) {
            int ms = Marks.parse(EntityUtil.displayName(s));
            if (ms < 0) {
                continue;
            }
            Shown was = shown.get(s.getId());
            Shown is = was != null && was.ms == ms ? was : new Shown(ms, a.ticks, was != null ? was.wool : wool(a, s));
            now.put(s.getId(), is);
            BowShot way = BowShot.at(eye, is.wool);
            if (way == null || shot.containsKey(s.getId())) {
                continue;
            }
            ways.put(s.getId(), way);
            double left = is.ms - (a.ticks - is.tick) * 50.0;
            // Letting go takes a tick, then the way to the server, whose countdown we see as late as that takes back.
            out.add(new Marks.Mark(s.getId(), left, 50 + a.roundTripMs + way.ticks() * 50));
        }
        shown.clear();
        shown.putAll(now);
        return out;
    }

    /** The middle of the wool block at {@code stand}, or the stand's own place when there is none. */
    private static Vec3 wool(Arena a, ArmorStand stand) {
        BlockPos at = stand.blockPosition();
        BlockPos best = null;
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-WOOL_SIDE, -WOOL_UP, -WOOL_SIDE), at.offset(WOOL_SIDE, WOOL_UP, WOOL_SIDE))) {
            if (WorldUtil.blockName(p).endsWith("_wool") && (best == null || p.distSqr(at) < best.distSqr(at))) {
                best = p.immutable();
            }
        }
        a.log("target '" + EntityUtil.displayName(stand) + "' at " + at.toShortString() + ", wool "
                + (best == null ? "not found" : best.toShortString()));
        return best == null ? stand.position() : Vec3.atCenterOf(best);
    }
}
