package io.github.bogdanvelicu.kelpie.modules.slayer;

import net.minecraft.world.phys.Vec3;

/**
 * An entity near the fight, as far as it matters there.
 *
 * @param type   its id's path ("enderman", "armor_stand")
 * @param name   the text over it, without colours, or ""
 * @param at     feet
 * @param eye    eyes; of a stand with a head on, the middle of that
 * @param item   what it carries, wears on the head or is (id's path: "beacon", "player_head"), or ""
 * @param riding whether it sits on something
 * @param aim    what a guardian's beam goes to, or null
 * @param angry  an Enderman that is after somebody: its mouth is open
 * @param look   the way its head points, level, or null while unknown
 */
record Thing(int id, String type, String name, Vec3 at, Vec3 eye, String item, boolean riding, Vec3 aim, boolean angry, Vec3 look) {
    Thing(int id, String type, String name, Vec3 at, Vec3 eye, String item, boolean riding, Vec3 aim) {
        this(id, type, name, at, eye, item, riding, aim, false, null);
    }

    /** Within 45 degrees. */
    private static final double FACING = 0.7;

    boolean is(String type) {
        return this.type.equals(type);
    }

    /** Whether its head points about at {@code p}; true while that is unknown. */
    boolean faces(Vec3 p) {
        double far = beside(p);
        return look == null || far < 0.5 || ((p.x - at.x) * look.x + (p.z - at.z) * look.z) / far > FACING;
    }

    double beside(Vec3 p) {
        return Math.hypot(at.x - p.x, at.z - p.z);
    }
}
