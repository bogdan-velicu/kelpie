package io.github.bogdanvelicu.kelpie.modules.qol;

import io.github.bogdanvelicu.kelpie.Kelpie;
import io.github.bogdanvelicu.kelpie.module.Category;
import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.setting.BooleanSetting;
import io.github.bogdanvelicu.kelpie.setting.NumberSetting;
import io.github.bogdanvelicu.kelpie.util.event.WorldListener;
import io.github.bogdanvelicu.kelpie.util.input.InputKey;
import io.github.bogdanvelicu.kelpie.util.input.InputManager;
import io.github.bogdanvelicu.kelpie.util.render.CameraHooks;
import io.github.bogdanvelicu.kelpie.util.rotation.Raycast;
import io.github.bogdanvelicu.kelpie.util.rotation.Rotation;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A camera that leaves the player and flies where the player's own keys and mouse steer it. The player stays put, facing
 * as before; a macro goes on, as its keys and clicks still reach the game ({@link CameraHooks.Override#blockMovement},
 * {@link InputManager#takeUserClicks}).
 *
 * <p>It can also look through another player's eyes. That only moves the camera there and does not make them vanilla's
 * camera entity: with one other than the player, vanilla stops sending the player's movement, and a macro would stand
 * still.
 */
public class FreeCam extends Module implements CameraHooks.Override {
    /** Between the framework, which adds the clicks of macros at the start of the tick, and vanilla's key handling. */
    private static final Identifier AFTER_MACRO_INPUT = Identifier.fromNamespaceAndPath(Kelpie.MOD_ID, "after_macro_input");
    /** How far from the camera a player to look through can always be, in blocks; more if the player's own reach is. */
    private static final double SPECTATE_REACH = 5;

    private final NumberSetting horizontalSpeed = number("Horizontal Speed", "How fast it flies along the ground, in blocks per second.", 20, 0.4, 60, 0.1);
    private final NumberSetting verticalSpeed = number("Vertical Speed", "How fast it rises (jump) and sinks (sneak), in blocks per second.", 20, 0.4, 60, 0.1);
    private final BooleanSetting spectate = bool("Spectate on Right-Click",
            "Right-click a player within 5 blocks of the camera, even behind a wall, to look through their eyes. "
                    + "Sneak to come back.", false);

    /** The flying camera, or null while Free Cam is off. */
    private FreeCamFlight flight;
    /** The player whose eyes are looked through, or null. */
    private Player spectated;
    /** The sneak press that ended spectating is still held; it must not make the camera sink. */
    private boolean ignoreSneak;

    public FreeCam() {
        super("Free Cam", Category.VISUALS, "Look around from anywhere: the camera flies off on its own and your player stays behind. Macros keep running.");
        WorldListener.onChange(() -> setEnabled(false));
        ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, AFTER_MACRO_INPUT);
        ClientTickEvents.START_CLIENT_TICK.register(AFTER_MACRO_INPUT, mc -> takeClicks());
    }

    /** There is no player yet at launch. */
    @Override
    public boolean restoresOnLaunch() {
        return false;
    }

    @Override
    protected void onEnable() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            setEnabled(false);
            return;
        }
        flight = new FreeCamFlight(player.getEyePosition(), player.getYRot(), player.getXRot());
        ignoreSneak = false;
        CameraHooks.install(this);
    }

    @Override
    protected void onDisable() {
        CameraHooks.uninstall(this);
        spectated = null;
        flight = null;
    }

    /** Keeps the player's own clicks from the game and acts on them instead. */
    private void takeClicks() {
        if (!isEnabled()) {
            return;
        }
        InputManager.takeUserClicks(InputKey.ATTACK);
        InputManager.releaseUserHold(InputKey.ATTACK);
        boolean used = InputManager.takeUserClicks(InputKey.USE) > 0;
        InputManager.releaseUserHold(InputKey.USE);
        boolean sneaked = InputManager.takeUserClicks(InputKey.SNEAK) > 0;
        if (spectated != null) {
            if (sneaked) {
                spectated = null;
                ignoreSneak = true;
            }
        } else if (used && spectate.isEnabled()) {
            spectated = playerInFront();
        }
    }

    /** The nearest player under the crosshair, or null. Walls do not matter, as the camera flies through them too. */
    private Player playerInFront() {
        EntityHitResult hit = Raycast.entityThroughWalls(flight.position(1), new Rotation(flight.yaw(), flight.pitch()),
                Math.max(SPECTATE_REACH, Raycast.entityReach()), e -> e instanceof Player);
        return hit == null ? null : (Player) hit.getEntity();
    }

    @Override
    public void onTick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            setEnabled(false);
            return;
        }
        if (spectated != null && spectated.isRemoved()) {
            spectated = null;
        }
        boolean sneak = InputManager.userDown(InputKey.SNEAK.mapping());
        ignoreSneak &= sneak;
        if (spectated != null || mc.gui.screen() != null) {
            flight.tick(0, 0, 0, 0, 0);
            return;
        }
        flight.tick(direction(InputKey.FORWARD, InputKey.BACK), direction(InputKey.LEFT, InputKey.RIGHT),
                (InputManager.userDown(InputKey.JUMP.mapping()) ? 1 : 0) - (sneak && !ignoreSneak ? 1 : 0),
                horizontalSpeed.getDouble(), verticalSpeed.getDouble());
    }

    private static int direction(InputKey positive, InputKey negative) {
        return (InputManager.userDown(positive.mapping()) ? 1 : 0) - (InputManager.userDown(negative.mapping()) ? 1 : 0);
    }

    /** Where the flying camera is, or null while Free Cam is off. */
    public Vec3 cameraPosition() {
        return flight == null ? null : flight.position(1);
    }

    /** The player whose eyes are looked through, or null. */
    public Player spectated() {
        return spectated;
    }

    // ------------------------------------------------------------------ CameraHooks.Override

    @Override
    public boolean active() {
        return flight != null;
    }

    @Override
    public int priority() {
        return 1;
    }

    @Override
    public Vec3 position(float partialTicks) {
        return spectated != null ? spectated.getEyePosition(partialTicks) : flight.position(partialTicks);
    }

    @Override
    public float yaw() {
        return spectated != null ? spectated.getViewYRot(partialTicks()) : flight.yaw();
    }

    @Override
    public float pitch() {
        return spectated != null ? spectated.getViewXRot(partialTicks()) : flight.pitch();
    }

    private static float partialTicks() {
        return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
    }

    @Override
    public void turn(double dx, double dy) {
        if (spectated == null) {
            flight.turn(dx, dy);
        }
    }

    @Override
    public boolean scroll(double amount) {
        return false;
    }

    @Override
    public boolean hides(Entity entity) {
        return entity == spectated;
    }

    @Override
    public boolean blockMovement() {
        return true;
    }
}
