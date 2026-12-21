package io.github.bogdanvelicu.kelpie.util.hypixel;

import net.minecraft.world.phys.Vec3;

/** Where an NPC stands: its name as it floats over it, the island ({@link NpcPlace#island}) and its feet. */
public record NpcSpot(String name, String island, double x, double y, double z) {
    public NpcSpot(String name, String island, Vec3 pos) {
        this(name, island, pos.x, pos.y, pos.z);
    }

    public Vec3 pos() {
        return new Vec3(x, y, z);
    }

    public double distanceTo(NpcSpot o) {
        return pos().distanceTo(o.pos());
    }
}
