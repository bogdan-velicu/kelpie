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
 * The turn is applied once per tick, at the <i>end</i> of the tick after modules ran. Vanilla then
 * interpolates the view between the previous and the new rotation across the frames until the next
 * tick ({@code Entity.getYRot(partialTick)} lerps {@code yRotO -> yRot}). Within a tick the view therefore
 * moves at constant speed, so what makes a turn look smooth is how little that speed changes from one tick
 * to the next: {@link RotationRequest.Easing#SMOOTH} speeds up by a bounded amount per tick and slows down
 * along a braking curve that lands on the target. The tick-level sequence of angles depends only on the requests;
 * there is no randomness.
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
    /** The last SMOOTH step, in degrees per tick: the next step may be at most {@code acceleration} faster. */
    private static float turnSpeed;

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
        lastStep = 0;
        turnSpeed = 0;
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
        lastStep = 0;
        turnSpeed = 0;
    }

    /**
     * One deterministic step toward {@code want}: {@code {yaw, pitch, step, remaining}}. {@code prevSpeed} is the
     * previous SMOOTH step, which limits how fast the turn may speed up.
     */
    static float[] step(float yaw, float pitch, Rotation want, RotationRequest r, float prevSpeed) {
        float dy = Rotation.wrap(want.yaw() - yaw);
        float dp = want.pitch() - pitch;
        float dist = (float) Math.sqrt(dy * dy + dp * dp);
        if (dist < 1.0e-3f) {
            return new float[] {yaw, pitch, 0f, 0f};
        }
        float step = switch (r.easing) {
            case LINEAR -> Math.min(dist, r.speed);
            case TRACK -> Math.min(dist, Math.min(r.speed, Math.max(dist * 0.45f, Math.min(0.6f, r.speed))));
            case SMOOTH -> {
                float a = r.acceleration();
                // Fastest speed from which the turn can still slow to a stop within dist, losing a per tick
                // (discrete v = sqrt(2 a d)). Speeding up is limited to +a per tick; slowing down is not, and the
                // step always heads straight for the target, so a moving target is never overshot.
                float brake = (float) (Math.sqrt(2.0 * a * dist + a * a / 4.0) - a / 2.0);
                yield Math.min(dist, Math.min(Math.min(r.speed, brake), Math.max(prevSpeed + a, Math.min(a, dist))));
            }
        };
        float k = step / dist;
        float ny = yaw + dy * k;
        float np = Rotation.clampPitch(pitch + dp * k);
        return new float[] {ny, np, step, dist - step};
    }

    private static void apply(LocalPlayer player, RotationRequest r, Rotation want) {
        float[] s = step(player.getYRot(), player.getXRot(), want, r, turnSpeed);
        turnSpeed = r.easing == RotationRequest.Easing.SMOOTH ? s[2] : 0f;
        if (s[2] > 0f) {
            // yRotO is left alone: vanilla lerps yRotO -> yRot over the coming frames.
            player.setYRot(s[0]);
            player.setXRot(s[1]);
        }
        lastStep = s[2];
        r.remaining = s[3];
    }
}
