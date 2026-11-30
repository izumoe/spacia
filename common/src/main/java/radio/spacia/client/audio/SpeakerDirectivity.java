package radio.spacia.client.audio;

/** Sixteen horizontal beams; multiroom speakers use the omnidirectional value -1. */
public final class SpeakerDirectivity {
    private static final double[] X = new double[16], Z = new double[16];
    static {
        for (int i = 0; i < 16; i++) { X[i] = Math.sin(i * Math.PI / 8); Z[i] = -Math.cos(i * Math.PI / 8); }
    }

    public static float gain(int direction, double dx, double dy, double dz) {
        if (direction < -1 || direction > 15 || !Double.isFinite(dx) || !Double.isFinite(dy) || !Double.isFinite(dz)) {
            throw new IllegalArgumentException("Invalid speaker direction");
        }
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (direction == -1 || distance == 0) return 1;
        double cosine = (dx * X[direction] + dz * Z[direction]) / distance;
        if (cosine >= 0.5) return 1;
        if (cosine <= -0.5) return 0.15f;
        double t = cosine + 0.5;
        return (float)(0.15 + 0.85 * t * t * (3 - 2 * t));
    }

    private SpeakerDirectivity() {}
}
