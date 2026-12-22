package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/** Stamina: in line with a hole of the next wall before it arrives, for a wall along each axis at once. */
final class StaminaRun implements DojoRun {
    private static final float TURN = 15f;
    /** Blocks a tick walked per unit of movement speed. */
    private static final double WALK = 2.2;
    /** Jump this many ticks before the wall arrives: then the feet are a block up when it does. */
    private static final double JUMP_TICKS = 3.5;
    /** The server hears of a jump late: up to this many ticks sooner, or the feet come down before the wall has passed. */
    private static final double MAX_EARLY = 2;
    private static final double SNEAK_TICKS = 6;

    private Walls walls;
    private Walls.Wall told;

    @Override
    public void tick(Arena a) {
        if (walls == null) {
            walls = new Walls((int) Math.floor(a.middle.x), a.floor(), (int) Math.floor(a.middle.z));
        }
        walls.look(a.solid(), a.ticks);
        Decision d = decide(walls, a.player.position(), a.middle, a.ticks, a.stats().speed() * WALK,
                Math.min(a.roundTripMs / 100.0, MAX_EARLY));
        a.sees(d.next != null, "walls");
        Steps.Move move = a.toward(d.spot, 0.12);
        if (d.jump && a.player.onGround()) {
            move = move.jumping();
        } else if (d.sneak) {
            move = move.sneaking();
        }
        a.hold(move);
        a.status = d.next == null ? "Waiting for a wall" : "Through the next wall";
        if (d.next != null) {
            // Facing it squarely: sideways steps then go straight along the wall.
            float yaw = d.next.acrossX ? d.next.direction > 0 ? 90 : -90 : d.next.direction > 0 ? 180 : 0;
            a.aim(yaw, 5, TURN);
            if (d.next != told) {
                told = d.next;
                a.log(String.format(Locale.ROOT, "wall across %s at %d, %.2f blocks a tick, holes %s, takes %s", d.next.acrossX ? "x" : "z",
                        d.next.at, d.next.speed * d.next.direction, walls.holes(d.next), d.next.hole));
            }
        }
    }

    /** Where to be, whether to jump or sneak now, and the wall that comes first (null for none). */
    record Decision(Vec3 spot, boolean jump, boolean sneak, Walls.Wall next) {
    }

    /** {@code walk} is how far the player gets in a tick (blocks), {@code early} how many ticks sooner to jump. */
    static Decision decide(Walls walls, Vec3 pos, Vec3 middle, int tick, double walk, double early) {
        double x = middle.x;
        double z = middle.z;
        boolean jump = false;
        boolean sneak = false;
        Walls.Wall next = null;
        double nextTicks = Double.MAX_VALUE;
        for (boolean acrossX : new boolean[]{true, false}) {
            double facing = acrossX ? pos.x : pos.z;
            double along = acrossX ? pos.z : pos.x;
            Walls.Wall w = walls.first(acrossX, facing, tick);
            if (w == null) {
                continue;
            }
            double ticks = w.ticksTo(facing, tick);
            Walls.Hole hole = walls.choose(w, along, ticks, walk);
            if (hole == null) {
                continue;
            }
            if (acrossX) {
                z = hole.along();
            } else {
                x = hole.along();
            }
            boolean inLine = Math.abs(hole.along() - along) < 0.35;
            jump |= inLine && hole.pass() == Walls.Pass.JUMP && ticks <= JUMP_TICKS + early && ticks > -1;
            sneak |= hole.pass() == Walls.Pass.SNEAK && ticks <= SNEAK_TICKS + early;
            if (ticks < nextTicks) {
                nextTicks = ticks;
                next = w;
            }
        }
        return new Decision(new Vec3(x, middle.y, z), jump, sneak, next);
    }
}
