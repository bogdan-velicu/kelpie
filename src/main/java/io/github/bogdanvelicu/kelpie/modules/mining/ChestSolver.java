package io.github.bogdanvelicu.kelpie.modules.mining;

import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.modules.common.ChestPicker;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.util.hypixel.ChestLock;
import io.github.bogdanvelicu.kelpie.util.hypixel.TreasureChests;
import io.github.bogdanvelicu.kelpie.util.input.Actuation;
import io.github.bogdanvelicu.kelpie.util.render.Render3D;
import net.minecraft.world.phys.AABB;

/**
 * Opens the treasure chests the player uncovers while mining in the Crystal Hollows ({@link TreasureChests}): turns to
 * each spot the lock shows, and gives the camera back when the chest is open. While a macro plays it only marks them.
 */
public class ChestSolver extends Module {
    private static final int GOLD = 0xFFFFAA00;
    private static final int SPOT = 0xFF55FF55;

    private final BooleanSetting aim = bool("Pick Locks", "Turn to each spot for you. Off: only mark them.", true);
    private final BooleanSetting walk = bool("Walk To Chest",
            "Walk around the chest when the lock is out of sight or too far away.", true).visibleWhen(aim::isEnabled);
    private final NumberSetting turnTime = number("Turn Time", "How long turning to a spot takes: 2 is twice as long, 0.5 half.",
            1, 0.3, 3, 0.05).visibleWhen(aim::isEnabled);

    private final ChestPicker picker = new ChestPicker(this);

    public ChestSolver() {
        super("Chest Solver", Category.MINING,
                "Opens the treasure chests you uncover in the Crystal Hollows by looking at each spot of the lock.");
    }

    /** The picker (gametest view). */
    public ChestPicker picker() {
        return picker;
    }

    @Override
    protected void onDisable() {
        picker.reset();
    }

    @Override
    public void onTick() {
        for (ChestLock c : TreasureChests.all()) {
            Render3D.blockBox(c.pos, GOLD, 0x30FFAA00, true);
            if (c.spot() != null) {
                Render3D.box(AABB.ofSize(c.spot(), 0.12, 0.12, 0.12), SPOT, true);
            }
        }
        if (!aim.isEnabled() || Actuation.othersInControl(this)) {
            picker.stop();
            return;
        }
        picker.tick(walk.isEnabled(), (float) (MiningMacro.TURN_SPEED / turnTime.getDouble()));
    }
}
