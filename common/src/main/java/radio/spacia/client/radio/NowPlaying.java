package radio.spacia.client.radio;

import java.util.UUID;

/** A brief announcement from the strongest audible station, with stable selection at equal volume. */
public final class NowPlaying {
    private UUID station;
    private String title = "";
    private int remainingTicks;
    private UUID candidate;
    private String candidateTitle = "";
    private float candidateGain;

    public void beginTick() {
        candidate = null;
        candidateTitle = "";
        candidateGain = 0;
    }

    public void hear(UUID source, String text, float gain) {
        if (text.isEmpty() || !Float.isFinite(gain) || gain <= 0) return;
        if (gain > candidateGain || gain == candidateGain && source.equals(station)) {
            candidate = source;
            candidateTitle = text;
            candidateGain = gain;
        }
    }

    public void tick(int duration, boolean itemNameVisible) {
        if (candidate == null) { clear(); return; }
        if (!candidate.equals(station) || !candidateTitle.equals(title)) {
            station = candidate;
            title = candidateTitle;
            remainingTicks = duration;
        } else if (!itemNameVisible && remainingTicks > 0) remainingTicks--;
    }

    public String title() { return remainingTicks > 0 ? title : ""; }

    public int alpha() { return Math.min(255, remainingTicks * 256 / 10); }

    public void remove(UUID removed) {
        if (removed.equals(station)) clear();
    }

    public void clear() {
        station = null;
        title = "";
        remainingTicks = 0;
        beginTick();
    }
}
