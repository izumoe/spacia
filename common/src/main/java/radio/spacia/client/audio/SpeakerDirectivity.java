package radio.spacia.client.audio;

/** Sixteen yaw angles with five wall tilts; multiroom speakers use direction -1. */
public final class SpeakerDirectivity {
    private static final double[] X = new double[16], Z = new double[16];
    private static final double[] Y = new double[5], HORIZONTAL = new double[5];
    static {
        for (int i = 0; i < 16; i++) { X[i] = Math.sin(i * Math.PI / 8); Z[i] = -Math.cos(i * Math.PI / 8); }
        for (int tilt = -2; tilt <= 2; tilt++) { Y[tilt + 2] = Math.sin(tilt * Math.PI / 8); HORIZONTAL[tilt + 2] = Math.cos(tilt * Math.PI / 8); }
    }

    public static float gain(int direction, int tilt, double dx, double dy, double dz) {
        if (direction < -1 || direction > 15 || tilt < -2 || tilt > 2 || !Double.isFinite(dx) || !Double.isFinite(dy) || !Double.isFinite(dz)) {
            throw new IllegalArgumentException("Invalid speaker direction");
        }
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (direction == -1 || distance == 0) return 1;
        double cosine = ((dx * X[direction] + dz * Z[direction]) * HORIZONTAL[tilt + 2] + dy * Y[tilt + 2]) / distance;
        if (cosine >= 0.5) return 1;
        if (cosine <= -0.5) return 0.15f;
        double t = cosine + 0.5;
        return (float)(0.15 + 0.85 * t * t * (3 - 2 * t));
    }

    private SpeakerDirectivity() {}
}
