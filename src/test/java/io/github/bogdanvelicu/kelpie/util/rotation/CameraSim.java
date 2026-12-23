package io.github.bogdanvelicu.kelpie.util.rotation;

/** The camera as {@link RotationManager} turns it for a SMOOTH request with the default acceleration, without a game. */
public final class CameraSim {
    private Turn.State s;

    public CameraSim(float yaw, float pitch) {
        s = new Turn.State(yaw, pitch, 0, 0, 0);
    }

    /** One tick toward an aim; returns how much the turn changed from the tick before (degrees per tick). */
    public float turn(float yaw, float pitch, float speed) {
        Turn.State n = Turn.smooth(s.yaw(), s.pitch(), s.yawSpeed(), s.pitchSpeed(), new Rotation(yaw, pitch), speed,
                Math.max(0.5f, speed * RotationRequest.DEFAULT_ACCELERATION));
        float jolt = (float) Math.hypot(n.yawSpeed() - s.yawSpeed(), n.pitchSpeed() - s.pitchSpeed());
        s = n;
        return jolt;
    }

    /** One tick of a hand on the mouse. */
    public float turn(HumanAim aim, Rotation want, boolean loose) {
        Rotation now = new Rotation(s.yaw(), s.pitch());
        Rotation to = loose ? aim.loosely(now, want) : aim.next(now, want);
        return turn(to.yaw(), to.pitch(), aim.speed());
    }

    public float pitch() {
        return s.pitch();
    }

    public float off(float yaw, float pitch) {
        return (float) Math.hypot(Rotation.wrap(yaw - s.yaw()), pitch - s.pitch());
    }

    public float yaw() {
        return s.yaw();
    }

    public float speed() {
        return s.speed();
    }
}
