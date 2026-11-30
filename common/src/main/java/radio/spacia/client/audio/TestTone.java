package radio.spacia.client.audio;

import java.util.concurrent.ScheduledFuture;

/** Generates a coherent 400 Hz mono tone on the demo's worker. */
final class TestTone implements Runnable {
    private final PcmBuffer buffer;
    private short[] samples;
    volatile ScheduledFuture<?> future;

    TestTone(PcmBuffer buffer) {
        this.buffer = buffer;
    }

    @Override
    public void run() {
        if (buffer.isClosed()) {
            if (future != null) future.cancel(false);
            return;
        }
        if (samples == null) {
            samples = new short[960];
            for (int i = 0; i < samples.length; i++) {
                samples[i] = (short)(8192 * Math.sin(2 * Math.PI * 400 * i / 48000));
            }
        }
        try {
            buffer.offer(samples);
        } catch (IllegalStateException closedDuringOffer) {
            if (future != null) future.cancel(false);
        }
    }
}
