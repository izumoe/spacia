package radio.spacia.client.audio;

/** A temporary music multiplier, independent of the player's saved volume settings. */
final class MusicDucking {
    private volatile float gain = 1;

    void tick(float radioAudibility) {
        if (!Float.isFinite(radioAudibility) || radioAudibility < 0 || radioAudibility > 1) {
            throw new IllegalArgumentException("Expected normalized radio audibility");
        }
        float target = 1 - 0.8f * radioAudibility;
        // Client ticks are 50 ms: fade down in 200 ms and back up in one second.
        gain = target < gain ? Math.max(target, gain - 0.2f) : Math.min(target, gain + 0.04f);
    }

    float gain() { return gain; }

    void reset() { gain = 1; }
}
