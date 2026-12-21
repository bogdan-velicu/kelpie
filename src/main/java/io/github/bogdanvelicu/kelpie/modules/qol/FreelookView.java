package io.github.bogdanvelicu.kelpie.modules.qol;

/** Where the Free Look camera is: its angles around the player and its distance, which glides to where it was zoomed. */
final class FreelookView {
    /** Vanilla's third-person distance (the default of {@code Attributes.CAMERA_DISTANCE}). */
    static final double START_DISTANCE = 4.0;
    /** Right behind the player's head. */
    static final double MIN_DISTANCE = 1.0;
    /** The most vanilla's {@code Attributes.CAMERA_DISTANCE} allows. */
    static final double MAX_DISTANCE = 32.0;
    /** Distance factor of one scroll notch, so a notch looks equally large from near and far. */
    static final double ZOOM_PER_NOTCH = 0.85;
    /** Time constant of the glide: 95% of a zoom is done after three of these. */
    static final double GLIDE_SECONDS = 0.08;
    /** Degrees per mouse unit, as in vanilla's {@code Entity.turn}. */
    static final float DEGREES_PER_UNIT = 0.15f;
    static final float MAX_PITCH = 90f;

    private float yaw;
    private float pitch;
    private double distance;
    private double targetDistance = START_DISTANCE;

    /** A view from behind a player facing {@code yaw}/{@code pitch}, coming in from {@code distance}. */
    FreelookView(float yaw, float pitch, double distance) {
        this.yaw = yaw;
        this.pitch = pitch;
        this.distance = distance;
    }

    /** Orbits by a mouse movement. */
    void turn(double dx, double dy) {
        yaw += (float) dx * DEGREES_PER_UNIT;
        pitch = Math.clamp(pitch + (float) dy * DEGREES_PER_UNIT, -MAX_PITCH, MAX_PITCH);
    }

    /** Zooms by {@code notches} of the scroll wheel; positive (scrolling up) comes closer. */
    void zoom(double notches) {
        targetDistance = Math.clamp(targetDistance * Math.pow(ZOOM_PER_NOTCH, notches), MIN_DISTANCE, MAX_DISTANCE);
    }

    /** Moves the distance towards the zoomed one; the result does not depend on how the time is split into frames. */
    void glide(double seconds) {
        distance = targetDistance + (distance - targetDistance) * Math.exp(-seconds / GLIDE_SECONDS);
    }

    float yaw() {
        return yaw;
    }

    float pitch() {
        return pitch;
    }

    double distance() {
        return distance;
    }
}
