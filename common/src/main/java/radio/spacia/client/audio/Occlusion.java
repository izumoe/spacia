package radio.spacia.client.audio;

/** Parallel paths: direct sound, low-pass transmission through ordinary blocks, and silent wool. */
record Occlusion(float directGain, float muffledGain) {
    static final Occlusion CLEAR = new Occlusion(1, 0);

    static Occlusion fromPaths(int ordinary, int wool, int total, boolean externalAcoustics) {
        if (total <= 0 || ordinary < 0 || wool < 0 || ordinary > total - wool) {
            throw new IllegalArgumentException("Invalid occlusion path counts");
        }
        float direct = (float)(total - wool - (externalAcoustics ? 0 : ordinary)) / total;
        float muffled = externalAcoustics ? 0 : 0.35f * ordinary / total;
        return new Occlusion(direct, muffled);
    }

    float gain() { return directGain + muffledGain; }
}
