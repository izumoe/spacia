package radio.spacia.client.audio;

public final class DistanceAttenuation {
    public static float gain(double distance, double range) {
        if (!Double.isFinite(distance) || distance < 0 || !Double.isFinite(range) || range <= 0) {
            throw new IllegalArgumentException("Distance must be finite and nonnegative; range must be positive");
        }
        double t = Math.min(distance / range, 1);
        return (float)(1 - t * t * (3 - 2 * t));
    }

    private DistanceAttenuation() {}
}
