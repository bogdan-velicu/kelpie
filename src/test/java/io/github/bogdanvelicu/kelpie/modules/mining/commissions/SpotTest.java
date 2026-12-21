package io.github.bogdanvelicu.kelpie.modules.mining.commissions;

import io.github.bogdanvelicu.kelpie.modules.mining.commissions.DwarvenCommissionsMacro.Spot;
import io.github.bogdanvelicu.kelpie.setting.StringListSetting;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SpotTest {
    @Test
    void readsASpotWithOrWithoutItsZone() {
        BlockPos at = new BlockPos(130, 154, -30);
        assertEquals(new Spot(null, at), DwarvenCommissionsMacro.parseSpot("130 154 -30"));
        assertEquals(new Spot("Royal Mines", at), DwarvenCommissionsMacro.parseSpot(" Royal Mines: 130 154 -30 "));
        assertEquals(new Spot("Rampart's Quarry", at), DwarvenCommissionsMacro.parseSpot("Rampart's Quarry: 130, 154, -30"));
        assertNull(DwarvenCommissionsMacro.parseSpot("130 154"));
        assertNull(DwarvenCommissionsMacro.parseSpot("Royal Mines"));
    }

    /** Spots with commas and without come back as they were typed. */
    @Test
    void spotsSurviveSaving() {
        List<String> spots = List.of("130 154 -30", "130, 154, -30", "Royal Mines: 1, 2, 3");
        StringListSetting saved = new StringListSetting("Spots", "");
        saved.set(spots);
        StringListSetting loaded = new StringListSetting("Spots", "");
        loaded.deserialize(saved.serialize());
        assertEquals(spots, loaded.get());
    }
}
