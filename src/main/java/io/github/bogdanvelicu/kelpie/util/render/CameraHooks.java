package io.github.bogdanvelicu.kelpie.util.render;

/**
 * The bridge between the client mixins ({@code io.github.bogdanvelicu.kelpie.mixin}) and feature code that wants to
 * take over the <b>view</b> without touching the player's heading — the adapter Free Look is built on.
 *
 * <p>Several overrides may be installed (Free Look, Free Cam). Of those that report {@link Override#active()}, the
 * one with the highest {@link Override#priority()} is used, the most recently installed among equals. While it is
 * active:
 * <ul>
 *   <li>mouse look deltas are routed to {@link Override#turn} instead of {@code LocalPlayer.turn}
 *       ({@code MouseHandlerMixin}), so the player keeps aiming/walking where they were;</li>
 *   <li>the camera's yaw/pitch come from {@link Override#yaw()}/{@link Override#pitch()}
 *       ({@code CameraMixin}, which replaces the entity view-rotation reads in
 *       {@code Camera.alignWithEntity}, so vanilla's third-person orbit/collision math still runs);</li>
 *   <li>the in-world scroll wheel goes to {@link Override#scroll} ({@code MouseHandlerMixin}) instead
 *       of changing the hotbar slot, when it returns {@code true};</li>
 *   <li>{@link Override#beforeFrame} runs once per frame, before the camera is placed ({@code CameraMixin}).</li>
 * </ul>
 * The hooked vanilla code is byte-identical on 26.2 and 26.4, so no per-version branches are needed.
 */
public final class CameraHooks {
    /** A view override (e.g. Free Look). */
    public interface Override {
        boolean active();

        /**
         * Which active override gets the view; the higher one wins. Free Cam is above the default because it also
         * takes the movement keys: another view in front of it would leave them flying a camera nobody sees.
         */
        default int priority() {
            return 0;
        }

        float yaw();

        float pitch();

        /** Mouse look delta (already sensitivity-scaled and inversion-applied, as vanilla passes it). */
        void turn(double dx, double dy);

        /** In-world scroll; return {@code true} to consume it. */
        boolean scroll(double amount);

        /**
         * Runs every frame before vanilla places the camera, also with the HUD hidden: the place to animate
         * something the placement reads. Used by Free Look.
         */
        default void beforeFrame() {
        }

        /**
         * Camera (eye) position for this frame, or {@code null} to keep vanilla's entity-following position.
         * A non-null position also renders the camera as detached, so the local player model is drawn
         * ({@code CameraMixin}). Used by Free Cam.
         */
        default net.minecraft.world.phys.Vec3 position(float partialTicks) {
            return null;
        }

        /** {@code true} for an entity not to draw: the one the camera is inside of ({@code LevelExtractorMixin}). */
        default boolean hides(net.minecraft.world.entity.Entity entity) {
            return false;
        }

        /**
         * World field of view for this frame, given vanilla's ({@code Camera.calculateFov}, via
         * {@code CameraMixin}). Default keeps vanilla's.
         */
        default float fov(float vanilla) {
            return vanilla;
        }

        /**
         * {@code true} to zero the local player's movement input (WASD/jump/sneak) while installed, even when
         * not {@link #active()}; the keys keep their pressed state for the override to read
         * ({@code KeyboardInputMixin}). Used by Free Cam.
         */
        default boolean blockMovement() {
            return false;
        }
    }

    /** Installed overrides, latest last. */
    private static final java.util.List<Override> installed = new java.util.concurrent.CopyOnWriteArrayList<>();

    private CameraHooks() {
    }

    /** Installs {@code override} (moving it to the front if already installed). */
    public static void install(Override override) {
        installed.remove(override);
        installed.add(override);
    }

    public static void uninstall(Override override) {
        installed.remove(override);
    }

    /** Whether any installed override blocks the player's movement input. Called from mixins. */
    public static boolean movementBlocked() {
        for (Override o : installed) {
            if (o.blockMovement()) {
                return true;
            }
        }
        return false;
    }

    /** Whether the active override has moved the camera off the player's eyes. Called from mixins. */
    public static boolean awayFromPlayer() {
        Override o = active();
        return o != null && o.position(1) != null;
    }

    /** Whether the active override hides {@code entity}. Called from mixins. */
    public static boolean hidden(net.minecraft.world.entity.Entity entity) {
        Override o = active();
        return o != null && o.hides(entity);
    }

    /** The active override with the highest priority (the latest of equals), else {@code null}. Called from mixins. */
    public static Override active() {
        Override best = null;
        for (Override o : installed) {
            if (o.active() && (best == null || o.priority() >= best.priority())) {
                best = o;
            }
        }
        return best;
    }
}
