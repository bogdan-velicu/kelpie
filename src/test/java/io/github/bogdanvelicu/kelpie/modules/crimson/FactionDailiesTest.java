package io.github.bogdanvelicu.kelpie.modules.crimson;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bogdanvelicu.kelpie.modules.common.Engage;
import io.github.bogdanvelicu.kelpie.testing.Mc;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallSkullBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The parts of Faction Dailies that need no game: whose side, which boss next, the Town Board's icons and claims. */
class FactionDailiesTest {
    @BeforeAll
    static void boot() {
        Mc.boot();
    }

    private static FactionQuest quest(String name, boolean done) {
        return new FactionQuest(name, 1, done, FactionQuest.kindOf(name));
    }

    @Test
    void theSideIsTheOneWhoseReputationTheTabShows() {
        assertEquals(FactionQuest.Side.MAGE, FactionQuest.Side.of(List.of("Faction Quests:", "§5Mage Reputation:", " 19,130")));
        assertEquals(FactionQuest.Side.BARBARIAN, FactionQuest.Side.of(List.of(" Barbarian Reputation: 1,070")));
        assertNull(FactionQuest.Side.of(List.of("Faction Quests:", " ✖ Mage Outlaw")), "a quest is no side");
        assertNull(FactionQuest.Side.of(List.of("Mage Reputation:", "Barbarian Reputation:")));
    }

    @Test
    void onlyOpenMinibossQuestsThatAreAllowedAreFought() {
        List<FactionQuest> q = List.of(quest("Bladesoul", true), quest("Ashfang", false), quest("Wither Soul", false),
                quest("Control Rank D", false));
        BlockPos at = new BlockPos(-361, 80, -431);
        assertEquals("Ashfang", BossPlan.next(q, n -> true, Map.of(), at, 0).name());
        assertNull(BossPlan.next(q, n -> !n.name().equals("Ashfang"), Map.of(), at, 0));
    }

    @Test
    void theBossThatCanBeFoughtSoonestIsNext() {
        List<FactionQuest> q = List.of(quest("Mage Outlaw", false), quest("Bladesoul", false));
        BlockPos spawn = new BlockPos(-361, 80, -431);
        assertEquals("Bladesoul", BossPlan.next(q, n -> true, Map.of(), spawn, 0).name());
        // Just killed and needed twice: the other one can be reached before it is back.
        assertEquals("Mage Outlaw", BossPlan.next(q, n -> true, Map.of("Bladesoul", 1_000L + BossPlan.RESPAWN_MS),
                new BlockPos(-294, 82, -517), 1_000).name());
        assertEquals("Bladesoul", BossPlan.next(List.of(quest("Bladesoul", false)), n -> true,
                Map.of("Bladesoul", 121_000L), spawn, 1_000).name(), "the only one left is waited for");
    }

    @Test
    void onlyAClaimIsAClaim() {
        assertTrue(TownBoard.claimable("Ashfang", List.of("", "§eClick to claim rewards!")));
        assertTrue(TownBoard.claimable("§aClick to collect!", List.of()));
        assertFalse(TownBoard.claimable("Ashfang", List.of("Kill the Ashfang miniboss 2 times!", "COMPLETE")));
        assertFalse(TownBoard.claimable("Wither Soul", List.of("Click to turn in 10 items!")));
        assertFalse(TownBoard.claimable("Close", List.of()));
    }

    @Test
    void aKilledBossIsClaimedBeforeItIsKilledAgain() {
        BossTally t = new BossTally();
        FactionQuest twice = new FactionQuest("Ashfang", 2, false, FactionQuest.Kind.MINIBOSS);
        List<FactionQuest> q = List.of(twice);
        t.killed("Ashfang");
        assertTrue(t.needsKill(twice), "it asks for two");
        t.killed("Ashfang");
        assertFalse(t.needsKill(twice));
        assertTrue(t.toClaim(twice), "though the tab list shows it as open");
        assertEquals(List.of(), t.boardVisited(q));
        assertTrue(t.needsKill(twice), "nothing to claim: one more");
        t.killed("Ashfang");
        assertEquals(List.of("Ashfang"), t.boardVisited(q), "and no more after that");
        assertFalse(t.needsKill(twice));
        assertFalse(t.toClaim(quest("Wither Soul", false)), "only bosses are killed");
    }

    @Test
    void aClaimedQuestIsOverThoughTheTabListIsBehind() {
        BossTally t = new BossTally();
        List<FactionQuest> q = List.of(quest("Bladesoul", false), quest("Ashfang", false));
        t.killed("Bladesoul");
        t.allClaimed(q);
        assertTrue(t.finished(q.get(0)));
        assertFalse(t.needsKill(q.get(0)));
        assertTrue(t.needsKill(q.get(1)), "that one was not killed yet");
    }

    @Test
    void theChatSaysWhichBossIsDown() {
        assertTrue(FactionDailies.saysDown("                 MAGMA BOSS DOWN!", "Magma Boss"));
        assertFalse(FactionDailies.saysDown("BLADESOUL DOWN!", "Magma Boss"));
        assertFalse(FactionDailies.saysDown("Someone: magma boss down!", "Magma Boss"));
    }

    @Test
    void whatIsLeftNamesTheAmounts() {
        assertEquals("Wither Soul x10, Control Rank D", FactionDailies.left(List.of(quest("Bladesoul", true),
                new FactionQuest("Wither Soul", 10, false, FactionQuest.Kind.FETCH_OR_FISH), quest("Control Rank D", false))));
    }

    @Test
    void aNameTagHighOverABigMobIsItsOwn() {
        AABB cube = new AABB(-4, 63, -4, 4, 71, 4);
        assertTrue(FactionDailies.under(new Vec3(1, 73, -1), cube));
        assertFalse(FactionDailies.under(new Vec3(7, 73, 0), cube), "another mob's");
        assertFalse(FactionDailies.under(new Vec3(0, 60, 0), cube), "below it");
        assertTrue(FactionDailies.under(new Vec3(0.2, 102, 0), new AABB(-0.3, 100, -0.3, 0.3, 101.8, 0.3)));
    }

    /** The Barbarian board as saved on the island: heads on the wall at z -690 to -686, floor at y 99. */
    private static BlockGetter board(int heads) {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (int i = 0; i < heads; i++) {
            blocks.put(new BlockPos(-584, 103, -690 + i),
                    Blocks.PLAYER_WALL_HEAD.defaultBlockState().setValue(WallSkullBlock.FACING, Direction.EAST));
        }
        BlockState planks = Blocks.SPRUCE_PLANKS.defaultBlockState();
        return new BlockGetter() {
            @Override
            public BlockState getBlockState(BlockPos p) {
                return p.getY() <= 99 || p.getX() <= -585 ? planks : blocks.getOrDefault(p, Blocks.AIR.defaultBlockState());
            }

            @Override
            public FluidState getFluidState(BlockPos p) {
                return getBlockState(p).getFluidState();
            }

            @Override
            public BlockEntity getBlockEntity(BlockPos p) {
                return null;
            }

            @Override
            public int getHeight() {
                return 256;
            }

            @Override
            public int getMinY() {
                return 0;
            }
        };
    }

    @Test
    void theIconsHangUnderTheRowOfHeads() {
        BlockGetter level = board(5);
        List<AABB> icons = TownBoard.icons(level, FactionQuest.Side.BARBARIAN.board, 12);
        assertEquals(5, icons.size());
        // Where the menus were opened by hand: x -583.95, y 102.25 to 102.41, z in these five blocks.
        double[] clicked = {-689.45, -688.50, -687.63, -686.56, -685.63};
        for (AABB icon : icons) {
            Vec3 c = icon.getCenter();
            assertEquals(1, java.util.Arrays.stream(clicked).filter(z -> Math.abs(z - c.z) < 0.5).count(), c.toString());
            assertEquals(-583.95, c.x, 0.01);
            assertTrue(FactionDailies.onIcon(new BlockHitResult(new Vec3(-584, 102.3, c.z), Direction.EAST,
                    BlockPos.containing(-585, 102, c.z), false), icon));
            List<BlockPos> spots = Engage.standSpots(level, icon, 2.7, Set.of(), FactionQuest.Side.BARBARIAN.board);
            assertFalse(spots.isEmpty(), "nowhere to click it from");
            assertEquals(100, spots.getFirst().getY());
        }
        assertFalse(FactionDailies.onIcon(new BlockHitResult(new Vec3(-584, 102.3, -688.5), Direction.EAST,
                new BlockPos(-585, 102, -689), false), icons.get(0)), "the icon two further");
    }

    @Test
    void anotherRowOfHeadsIsNoBoard() {
        assertEquals(List.of(), TownBoard.icons(board(3), FactionQuest.Side.BARBARIAN.board, 12));
        assertEquals(List.of(), TownBoard.icons(board(0), FactionQuest.Side.BARBARIAN.board, 12));
    }
}
