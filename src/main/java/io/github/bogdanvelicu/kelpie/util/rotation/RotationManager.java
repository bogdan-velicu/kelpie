package io.github.bogdanvelicu.kelpie.util.rotation;

import io.github.bogdanvelicu.kelpie.module.Module;
import io.github.bogdanvelicu.kelpie.util.render.CameraHooks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * The one place that turns the player. Modules (and the path executor) <b>request</b> a target with a
 * priority and a speed; each client tick the highest-priority live request (newest wins a tie) eases the
 * player's yaw/pitch toward its target.
 *
 * <h2>Smoothness and determinism</h2>
 * The turn is applied once per tick, at the <i>end</i> of the tick after modules ran, and that is the rotation the game
 * plays with. Vanilla draws the player's own view at exactly that rotation, without easing (it expects the mouse to turn
 * it every frame), which shows a turn as twenty small jumps a second. So while a request steers, the view is drawn in
 * between the last tick's rotation and this one's ({@link #viewYaw}, {@link #viewPitch}, applied by
 * {@code LocalPlayerMixin}), and at the next tick it is exactly there.
 * {@link RotationRequest.Easing#SMOOTH} changes the speed and the direction of a turn gradually ({@link Turn}), also
 * from one request to the next. The tick-level sequence of angles depends only on the requests; there is no randomness.
 *
 * <h2>Free Look</h2>
 * Only the player's heading is written — never the camera. While a {@link CameraHooks} view override
 * (Free Look) is active the camera keeps following the player's mouse and the player's aim keeps easing
 * underneath it, which is the intended combination (look around while a macro aims).
 *
 * <h2>Ownership</h2>
 * One request per owner: a new {@link #request} from the same owner replaces the old one, so calling it
 * every tick is fine. Requests end when cancelled, expired, their target vanishes, their owner module is
 * disabled, or the world changes.
 *
 * <p>Client thread only.
 */
public final class RotationManager {
    /** Path walking — anything else a module asks for wins over it. */
    public static final int PRIORITY_PATH = 10;
    public static final int PRIORITY_NORMAL = 50;
    /** Aiming at a combat/mining target. */
    public static final int PRIORITY_AIM = 100;

    private static final List<RotationRequest> REQUESTS = new ArrayList<>();
    private static long sequence;
    private static RotationRequest current;
    private static float lastStep;
    /** How fast the camera turned in the last tick, degrees per tick: the next request goes on from there. */
    private static float yawSpeed;
    private static float pitchSpeed;
    /** The same one tick earlier: how the turn being drawn now began. */
    private static float yawSpeedBefore;
    private static float pitchSpeedBefore;

    private RotationManager() {
    }

    // --- requests --------------------------------------------------------------------------------

    /**
     * Ask to turn toward {@code target}. Replaces {@code owner}'s previous request.
     *
     * @param priority higher wins; see the {@code PRIORITY_*} constants
     * @param speed    maximum degrees per tick (e.g. 10 = brisk, 30 = snappy, 4 = slow)
     */
    public static RotationRequest request(Object owner, RotationTarget target, int priority, float speed) {
        cancelAll(owner);
        RotationRequest r = new RotationRequest(owner, target, priority, speed, ++sequence);
        REQUESTS.add(r);
        return r;
    }

    public static RotationRequest lookAt(Object owner, Vec3 point, int priority, float speed) {
        return request(owner, RotationTarget.point(point), priority, speed);
    }

    public static RotationRequest lookAt(Object owner, Entity entity, int priority, float speed) {
        return request(owner, RotationTarget.entity(entity), priority, speed);
    }

    public static RotationRequest lookAt(Object owner, float yaw, float pitch, int priority, float speed) {
        return request(owner, RotationTarget.angles(yaw, pitch), priority, speed);
    }

    /** End every request of {@code owner}. */
    public static void cancelAll(Object owner) {
        for (RotationRequest r : REQUESTS) {
            if (r.owner == owner) {
                r.cancelled = true;
            }
        }
    }

    /** The request steering the player this tick, or {@code null}. */
    public static RotationRequest current() {
        return current;
    }

    /** True while any live request exists. */
    public static boolean isBusy() {
        return current != null;
    }

    /** True when the controlling request is within {@code toleranceDegrees} of its target. */
    public static boolean isOnTarget(float toleranceDegrees) {
        RotationRequest c = current;
        return c != null && c.isOnTarget(toleranceDegrees);
    }

    /** Debug read-out for the Rotation Debug HUD. */
    public record DebugState(Rotation target, String owner, String description, int priority, float remaining,
                             float lastStep, int requests, boolean freeLook) {
    }

    /** The manager's state, or {@code null} while idle. */
    public static DebugState debugState() {
        RotationRequest c = current;
        if (c == null) {
            return null;
        }
        String owner = c.owner instanceof Module m ? m.getName() : c.owner.getClass().getSimpleName();
        return new DebugState(c.lastResolved, owner, c.describe(), c.priority, c.remaining, lastStep,
                REQUESTS.size(), CameraHooks.active() != null);
    }

    // --- framework lifecycle ---------------------------------------------------------------------

    /** Drop everything (world change). Framework only. */
    public static void reset() {
        REQUESTS.clear();
        current = null;
        rest();
    }

    /** In place of {@link #tick} while a menu is open: nothing turns, and the requests go on from here once it closes. */
    public static void pause() {
        current = null;
        rest();
    }

    /** End-of-tick driver, called from {@code Actuation}. Framework only. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        current = null;
        if (player == null) {
            return;
        }
        for (Iterator<RotationRequest> it = REQUESTS.iterator(); it.hasNext(); ) {
            RotationRequest r = it.next();
            if (r.owner instanceof Module m && !m.isEnabled()) {
                r.cancelled = true;
            }
            if (r.ticksLeft == 0) {
                r.cancelled = true;
            }
            if (r.cancelled) {
                it.remove();
            }
        }
        while (!REQUESTS.isEmpty()) {
            RotationRequest best = null;
            for (RotationRequest r : REQUESTS) {
                if (best == null || r.priority > best.priority
                        || (r.priority == best.priority && r.sequence > best.sequence)) {
                    best = r;
                }
            }
            Rotation want = best.target.resolve(player);
            if (want == null) {
                best.cancelled = true;
                best.lastResolved = null;
                REQUESTS.remove(best);
                continue;
            }
            best.lastResolved = want;
            current = best;
            apply(player, best, want);
            if (best.ticksLeft > 0) {
                best.ticksLeft--;
            }
            if (best.cancelOnTargetTolerance >= 0 && best.remaining <= best.cancelOnTargetTolerance) {
                best.cancelled = true;
            }
            return;
        }
        rest();
    }

    private static void rest() {
        lastStep = 0;
        yawSpeed = 0;
        pitchSpeed = 0;
        yawSpeedBefore = 0;
        pitchSpeedBefore = 0;
    }

    private static void apply(LocalPlayer player, RotationRequest r, Rotation want) {
        float yaw = player.getYRot();
        float pitch = player.getXRot();
        Turn.State s = switch (r.easing) {
            case LINEAR -> Turn.straight(yaw, pitch, want, r.speed);
            case TRACK -> {
                float dist = (float) Math.hypot(Rotation.wrap(want.yaw() - yaw), want.pitch() - pitch);
                yield Turn.straight(yaw, pitch, want, Math.min(r.speed, Math.max(dist * 0.45f, Math.min(0.6f, r.speed))));
            }
            case SMOOTH -> Turn.smooth(yaw, pitch, yawSpeed, pitchSpeed, want, r.speed, r.acceleration());
        };
        yawSpeedBefore = yawSpeed;
        pitchSpeedBefore = pitchSpeed;
        yawSpeed = s.yawSpeed();
        pitchSpeed = s.pitchSpeed();
        if (s.speed() > 0f) {
            // The old rotation is left alone: the frames until the next tick are drawn in between.
            player.setYRot(s.yaw());
            player.setXRot(s.pitch());
        }
        lastStep = s.speed();
        r.remaining = s.remaining();
    }

    // --- the view between two ticks --------------------------------------------------------------

    /** The yaw to draw between the last tick ({@code from}) and this one ({@code to}); see {@link Turn#between}. */
    public static float viewYaw(float from, float to, float partialTick) {
        return Turn.between(from, to, yawSpeedBefore, partialTick);
    }

    public static float viewPitch(float from, float to, float partialTick) {
        return Turn.between(from, to, pitchSpeedBefore, partialTick);
    }
}
