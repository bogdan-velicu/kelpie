package io.github.bogdanvelicu.kelpie.modules.mining.commissions;

import io.github.bogdanvelicu.kelpie.testing.Mc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which polished diorite counts as titanium left in a vein ({@link CommissionMacroBase#veinTitanium}). */
class VeinTitaniumTest {
    @BeforeAll
    static void boot() {
        Mc.boot();
    }

    /** Light blue wool (High mithril), by id: 26.4 keeps wool in a colour collection, not one constant per colour. */
    static BlockState blueWool() {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK
                .getValue(net.minecraft.resources.Identifier.tryParse("minecraft:light_blue_wool")).defaultBlockState();
    }

    /** Stone everywhere except the blocks set; a small world for the check. */
    static final class World implements BlockGetter {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();

        World set(int x, int y, int z, BlockState s) {
            blocks.put(new BlockPos(x, y, z), s);
            return this;
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return blocks.getOrDefault(pos, Blocks.STONE.defaultBlockState());
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public int getHeight() {
            return 256;
        }

        @Override
        public int getMinY() {
            return 0;
        }
    }

    @Test
    void titaniumOpenToTheAirInAVeinCounts() {
        World w = new World().set(0, 64, 0, Blocks.POLISHED_DIORITE.defaultBlockState())
                .set(0, 65, 0, Blocks.AIR.defaultBlockState())
                .set(1, 64, 0, blueWool());
        assertTrue(CommissionMacroBase.veinTitanium(w, new BlockPos(0, 64, 0)));
        World mined = new World().set(0, 64, 0, Blocks.POLISHED_DIORITE.defaultBlockState())
                .set(0, 64, 1, Blocks.AIR.defaultBlockState())
                .set(-1, 63, 1, Blocks.BEDROCK.defaultBlockState());
        assertTrue(CommissionMacroBase.veinTitanium(mined, new BlockPos(0, 64, 0)), "next to a mined (bedrock) vein block");
    }

    @Test
    void buriedOrDecorativeDioriteDoesNot() {
        World buried = new World().set(0, 64, 0, Blocks.POLISHED_DIORITE.defaultBlockState())
                .set(1, 64, 0, blueWool());
        assertFalse(CommissionMacroBase.veinTitanium(buried, new BlockPos(0, 64, 0)), "not open to the air");
        World wall = new World().set(0, 64, 0, Blocks.POLISHED_DIORITE.defaultBlockState())
                .set(0, 65, 0, Blocks.AIR.defaultBlockState());
        assertFalse(CommissionMacroBase.veinTitanium(wall, new BlockPos(0, 64, 0)), "a stone wall, no vein around it");
    }
}
