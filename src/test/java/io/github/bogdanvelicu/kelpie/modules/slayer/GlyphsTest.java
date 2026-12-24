package io.github.bogdanvelicu.kelpie.modules.slayer;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GlyphsTest {
    private static final Vec3 BOSS = new Vec3(0.5, 64, 0.5);
    private static final BlockPos SPOT = new BlockPos(6, 64, 0);

    private final Glyphs glyphs = new Glyphs();

    private List<Glyphs.Glyph> see(long tick, boolean holding, List<Glyphs.Thrown> thrown, List<BlockPos> blocks) {
        return glyphs.update(tick, BOSS, holding, thrown, blocks, 64);
    }

    @Test
    void followsOneFromTheHandsToTheGround() {
        assertTrue(see(0, false, List.of(), List.of()).isEmpty());
        assertEquals(Glyphs.Where.HELD, see(1, true, List.of(), List.of()).getFirst().where());
        assertEquals(Glyphs.Where.FLYING, see(41, false, List.of(new Glyphs.Thrown(7, BOSS.add(0, 2, 0))), List.of())
                .getFirst().where());
        see(50, false, List.of(new Glyphs.Thrown(7, new Vec3(5.5, 65, 0.5))), List.of());
        assertEquals(new Glyphs.Glyph(Glyphs.Where.PLACED, Vec3.atBottomCenterOf(SPOT), 100),
                see(51, false, List.of(), List.of(SPOT)).getFirst());
        assertEquals(70, see(81, false, List.of(), List.of(SPOT)).getFirst().left());
        assertTrue(see(90, false, List.of(), List.of()).isEmpty());
        assertEquals(1, glyphs.removed());
    }

    @Test
    void foreseesWhereItComesDown() {
        double y = 66;
        double v = 0.5;
        double x = 0.5;
        List<Glyphs.Glyph> seen = List.of();
        for (int t = 0; t < 4; t++) {
            seen = see(t, false, List.of(new Glyphs.Thrown(7, new Vec3(x, y, 0.5))), List.of());
            x += 0.4;
            v -= 0.05;
            y += v;
        }
        while (y > 64) {
            x += 0.4;
            v -= 0.05;
            y += v;
        }
        assertEquals(x, seen.getFirst().at().x, 0.5);
        assertEquals(64, seen.getFirst().at().y);
    }

    @Test
    void anotherBossesAreLeftAlone() {
        BlockPos old = new BlockPos(3, 64, 3);
        see(0, false, List.of(), List.of(old));
        assertTrue(see(1, true, List.of(new Glyphs.Thrown(9, new Vec3(12, 66, 0))), List.of(old)).stream()
                .allMatch(x -> x.where() == Glyphs.Where.HELD), "there before the fight, or thrown far from the boss");
        see(20, false, List.of(new Glyphs.Thrown(9, new Vec3(7, 65, 0.5))), List.of(old));
        assertTrue(see(21, false, List.of(), List.of(old, SPOT)).isEmpty(), "where the other's came down");
    }

    @Test
    void oneThatLandsUnseenCountsWhenTheBossJustHeldIt() {
        see(0, true, List.of(), List.of());
        assertEquals(1, see(30, false, List.of(), List.of(SPOT)).size());
    }

    @Test
    void oneThatStaysAStandIsDownWhenItStopsMoving() {
        for (int t = 0; t < 20; t++) {
            see(t, false, List.of(new Glyphs.Thrown(7, new Vec3(0.5 + Math.min(t, 8) * 0.7, 64, 0.5))), List.of());
        }
        Glyphs.Glyph x = see(20, false, List.of(new Glyphs.Thrown(7, new Vec3(6.1, 64, 0.5))), List.of()).getFirst();
        assertEquals(Glyphs.Where.PLACED, x.where());
        assertEquals(88, x.left());
    }
}
