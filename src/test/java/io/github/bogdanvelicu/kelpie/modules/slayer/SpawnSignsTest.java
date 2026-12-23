package io.github.bogdanvelicu.kelpie.modules.slayer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class SpawnSignsTest {
    @Test
    void saysWhatWasNearTheKillAndWhen() {
        SpawnSigns signs = new SpawnSigns();
        Vec3 kill = new Vec3(10, 64, 10);
        signs.add("sound old", kill, 0);
        signs.add("particle witch", kill.add(0, 2, 0), 4_000);
        signs.add("particle witch", kill.add(1, 1, 0), 4_600);
        signs.add("sound far", kill.add(20, 0, 0), 4_700);
        assertEquals("particle witch x2 (1000 to 400 ms before)", signs.near(List.of(kill), 5_000));
        assertEquals("nothing heard or seen", signs.near(List.of(), 5_000));
    }

    @Test
    void theSoundBeforeABossTellsOfItWhereTheMobDied() {
        SpawnSigns signs = new SpawnSigns();
        Vec3 kill = new Vec3(10, 64, 10);
        signs.add("sound entity.enderman.death 1.0", kill, 1_000);
        signs.add("sound entity.arrow.shoot 0.7", kill, 1_000); // the player's bow, too
        assertFalse(signs.coming(List.of(kill), 1_050));
        signs.add("sound entity.wither.shoot 0.7", kill.add(30, 0, 0), 1_050);
        assertFalse(signs.coming(List.of(kill), 1_100), "somebody else's");
        signs.add("sound entity.wither.shoot 0.7", kill.add(0, 1, 0), 1_100);
        assertTrue(signs.coming(List.of(kill), 1_100));
        assertFalse(signs.coming(List.of(kill), 5_000));
    }
}
