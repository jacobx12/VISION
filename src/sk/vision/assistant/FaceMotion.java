package sk.vision.assistant;

/** Deterministic lightweight head-pose animation shared by face renderers. */
public final class FaceMotion {
    private FaceMotion() {}

    public static final class Pose {
        public final float yaw, pitch, roll, bob;
        Pose(float yaw, float pitch, float roll, float bob) {
            this.yaw = yaw; this.pitch = pitch; this.roll = roll; this.bob = bob;
        }
    }

    public static Pose sample(float seconds, int state, float gazeX,
                              float gazeY, int motion, float radius) {
        float motionScale = motion == FaceView.MOTION_STILL ? 0.08f
                : motion == FaceView.MOTION_CALM ? 0.45f : 1f;
        float activity = state == FaceView.SPEAKING ? 1.0f
                : state == FaceView.LISTENING ? 1.18f
                : state == FaceView.THINKING ? 1.35f
                : state == FaceView.ALARM ? 1.7f
                : state == FaceView.GAMING ? 1.25f : 0.82f;
        float yaw = gazeX * 3.8f
                + (float) Math.sin(seconds * 0.47f) * 1.45f * activity;
        float pitch = gazeY * 2.5f
                + (float) Math.sin(seconds * 0.83f + 0.7f) * 0.85f * activity;
        float roll = (float) Math.sin(seconds * 0.39f + 1.1f) * 1.15f * activity;
        float bob = (float) Math.sin(seconds * 1.65f) * radius * 0.010f * activity;
        if (state == FaceView.THINKING) roll -= 1.2f;
        if (state == FaceView.LISTENING) pitch -= 0.8f;
        if (state == FaceView.ALARM) {
            roll += (float) Math.sin(seconds * 5.2f) * 1.6f;
        }
        return new Pose(yaw * motionScale, pitch * motionScale,
                roll * motionScale, bob * motionScale);
    }
}
