package io.github.bogdanvelicu.kelpie.modules.slayer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class ReactionsTest {
    private static final Vec3 AT = new Vec3(5, 64, 0);

    private static Fight fight(long tick, List<Glyphs.Glyph> glyphs, List<Fight.Head> heads) {
        return new Fight(tick, Fight.Phase.DAMAGE, 10, 4, 0.3, -1, 1, AT, glyphs, heads, null, null, Fight.Kit.NONE, AT, 0, p -> true, p -> null);
    }

    /** Ticks until it is noticed. */
    private static int after(Reactions r, List<Glyphs.Glyph> glyphs, List<Fight.Head> heads) {
        for (int t = 0; t < 100; t++) {
            Fight f = r.noticed(fight(t, glyphs, heads));
            if (f.glyphs().size() + f.heads().size() > 0) {
                return t;
            }
        }
        return -1;
    }

    @Test
    void aHeadIsNoticedAfterAMomentThatDiffers() {
        Set<Integer> all = new HashSet<>();
        for (int seed = 0; seed < 50; seed++) {
            int t = after(new Reactions(new Random(seed)), List.of(), List.of(new Fight.Head(1, AT, 0)));
            assertTrue(t >= 6 && t <= 12, "after " + t);
            all.add(t);
        }
        assertTrue(all.size() >= 4, "always the same: " + all);
    }

    @Test
    void aBeaconToo() {
        int t = after(new Reactions(new Random(1)), List.of(new Glyphs.Glyph(Glyphs.Where.FLYING, AT, 100)), List.of());
        assertTrue(t >= 4 && t <= 9, "after " + t);
    }

    @Test
    void oneAboutToGoOffIsNotWaitedFor() {
        assertTrue(after(new Reactions(new Random(1)), List.of(new Glyphs.Glyph(Glyphs.Where.PLACED, AT, 20)), List.of()) <= 2);
    }

    @Test
    void whereItLandsIsNoNewBeacon() {
        Reactions r = new Reactions(new Random(1));
        for (int t = 0; t < 12; t++) {
            r.noticed(fight(t, List.of(new Glyphs.Glyph(Glyphs.Where.FLYING, AT, 100)), List.of()));
        }
        assertEquals(1, r.noticed(fight(12, List.of(new Glyphs.Glyph(Glyphs.Where.PLACED, AT.add(1, 0, 1), 100)), List.of())).glyphs().size());
    }
}
