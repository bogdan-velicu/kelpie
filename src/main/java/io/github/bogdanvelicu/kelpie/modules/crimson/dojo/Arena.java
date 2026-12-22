package io.github.bogdanvelicu.kelpie.modules.crimson.dojo;

import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.util.client.ChatUtil;
import io.github.bogdanvelicu.kelpie.util.client.DebugLog;
import io.github.bogdanvelicu.kelpie.util.game.EntityUtil;
import io.github.bogdanvelicu.kelpie.util.game.ItemUtil;
import io.github.bogdanvelicu.kelpie.util.input.InputKey;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.path.MoveSim;
import io.github.bogdanvelicu.kelpie.util.path.PathExecutor;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationManager;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationRequest;
import io.github.bogdanvelicu.kelpie.util.rotation.RotationTarget;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** What a test sees of the game and does in it: one run of one test, for the module that plays it. */
final class Arena {
    /** Nothing to do for this long (ticks) is said once in chat, so that a changed test does not look like a broken macro. */
    private static final int NOTHING_LIMIT = 200;
    private static final InputKey[] KEYS = {InputKey.FORWARD, InputKey.BACK, InputKey.LEFT, InputKey.RIGHT, InputKey.JUMP,
            InputKey.SNEAK, InputKey.SPRINT};

    final Module owner;
    /** Where the player stood when the test began: the middle of the floor. */
    final Vec3 middle;
    /** Milliseconds to the server and back. */
    final int roundTripMs;
    LocalPlayer player;
    /** Ticks since the test began. */
    int ticks;
    String status = "";
    private int nothing;

    Arena(Module owner, Vec3 middle, int roundTripMs) {
        this.owner = owner;
        this.middle = middle;
        this.roundTripMs = roundTripMs;
    }

    /** The y of the player's feet on the floor, as a block. */
    int floor() {
        return (int) Math.floor(middle.y + 0.01);
    }

    Solid solid() {
        var level = player.level();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        return (x, y, z) -> !level.getBlockState(p.set(x, y, z)).getCollisionShape(level, p).isEmpty();
    }

    Steps.Body body() {
        return new Steps.Body(player.position(), player.getDeltaMovement(), player.getYRot(), player.onGround(), player.isSprinting());
    }

    MoveSim.Stats stats() {
        return PathExecutor.stats(player);
    }

    // --- acting

    /** Presses exactly the keys of {@code move} from the next tick on. */
    void hold(Steps.Move move) {
        boolean[] down = {move.forward(), move.back(), move.left(), move.right(), move.jump(), move.sneak(), move.sprint()};
        for (int i = 0; i < KEYS.length; i++) {
            InputManager.set(owner, KEYS[i], down[i]);
        }
    }

    /** The keys toward {@code spot}, whichever way the camera looks. */
    Steps.Move toward(Vec3 spot, double tolerance) {
        return Steps.toward(player.level(), stats(), body(), spot, tolerance);
    }

    void goTo(Vec3 spot, double tolerance) {
        hold(toward(spot, tolerance));
    }

    /** Turns to {@code point}, at most {@code speed} degrees a tick. */
    RotationRequest aim(Vec3 point, float speed) {
        return RotationManager.request(owner, RotationTarget.point(point), RotationManager.PRIORITY_AIM, speed);
    }

    RotationRequest aim(float yaw, float pitch, float speed) {
        return RotationManager.lookAt(owner, yaw, pitch, RotationManager.PRIORITY_AIM, speed);
    }

    void click() {
        InputManager.leftClick(owner);
    }

    /** Takes {@code slot} (0 to 8) in hand; whether it already was. */
    boolean select(int slot) {
        if (InputManager.selectedHotbar() == slot) {
            return true;
        }
        InputManager.selectHotbar(slot);
        return false;
    }

    // --- seeing

    /** Living mobs that match, on the arena's level. */
    List<LivingEntity> mobs(Predicate<Entity> which) {
        List<LivingEntity> out = new ArrayList<>();
        for (Entity e : EntityUtil.where(e -> which.test(e) && EntityUtil.isMob(e))) {
            if (Math.abs(e.getY() - middle.y) < 6 && e.position().distanceTo(middle) < 40) {
                out.add((LivingEntity) e);
            }
        }
        return out;
    }

    /** The item id on {@code e}'s head ("iron_helmet"), or "". */
    static String helmet(LivingEntity e) {
        return ItemUtil.vanillaId(e.getItemBySlot(EquipmentSlot.HEAD));
    }

    /** The item ids of the hotbar. */
    List<String> hotbar() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            out.add(ItemUtil.vanillaId(player.getInventory().getItem(i)));
        }
        return out;
    }

    // --- telling

    void log(String message) {
        DebugLog.log("dojo", message);
    }

    /** Call every tick with whether what the test is about is there: missing for long, it is said once. */
    void sees(boolean there, String what) {
        if (there) {
            nothing = nothing < NOTHING_LIMIT ? 0 : nothing; // said already: not again in this run
        } else if (++nothing == NOTHING_LIMIT) {
            ChatUtil.sendPrefixed("§eDojo: no " + what + " to be seen for 10 seconds. If there are some, save a bug report.");
            log("no " + what + " seen for " + NOTHING_LIMIT + " ticks");
        }
    }
}
