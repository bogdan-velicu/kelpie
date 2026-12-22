package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import net.minecraft.world.phys.Vec3;

/** A fully drawn arrow's way to a point: how high to aim and how long it flies. */
record BowShot(float yaw, float pitch, double ticks) {
    /** Blocks a tick at the bow, the share of it kept each tick, and the fall gained each tick. */
    static final double SPEED = 3.0;
    static final double DRAG = 0.99;
    static final double GRAVITY = 0.05;
    /** The arrow starts this far below the eyes. */
    static final double BELOW_EYE = 0.1;

    private static final double STEEPEST = Math.toRadians(80);

    /** The shot from {@code eye} that passes through {@code target}, or null when it is out of range. */
    static BowShot at(Vec3 eye, Vec3 target) {
        double dx = target.x - eye.x;
        double dz = target.z - eye.z;
        double flat = Math.hypot(dx, dz);
        double up = target.y - (eye.y - BELOW_EYE);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        double angle = Math.atan2(up, flat);
        double ticks = 0;
        for (int i = 0; i < 20; i++) {
            double[] f = flight(angle, flat);
            if (f == null) {
                return null;
            }
            ticks = f[1];
            double miss = up - f[0];
            if (Math.abs(miss) < 0.005) {
                break;
            }
            angle += miss * Math.cos(angle) * Math.cos(angle) / flat;
            if (angle > STEEPEST) {
                return null;
            }
        }
        return new BowShot(yaw, (float) -Math.toDegrees(angle), ticks);
    }

    /** Height above the start and ticks flown when an arrow shot up at {@code angle} is {@code flat} blocks away; null if never. */
    private static double[] flight(double angle, double flat) {
        double vx = SPEED * Math.cos(angle);
        double vy = SPEED * Math.sin(angle);
        double x = 0;
        double y = 0;
        for (int t = 0; t < 100; t++) {
            if (x + vx >= flat) {
                double part = (flat - x) / vx;
                return new double[]{y + vy * part, t + part};
            }
            x += vx;
            y += vy;
            vx *= DRAG;
            vy = vy * DRAG - GRAVITY;
        }
        return null;
    }
}
