package radio.spacia.client.audio;

import java.nio.ByteBuffer;

/** Bounded mono PCM queue. Overflow drops old samples to stay near live audio. */
public final class PcmBuffer implements AutoCloseable {
    private final short[] samples;
    private int start;
    private int size;
    private boolean closed;

    public PcmBuffer(int capacitySamples) {
        if (capacitySamples <= 0) throw new IllegalArgumentException("PCM capacity must be positive");
        samples = new short[capacitySamples];
    }

    public synchronized void offer(short[] input) {
        if (closed) throw new IllegalStateException("PCM buffer is closed");
        int offset = Math.max(0, input.length - samples.length);
        int count = input.length - offset;
        int discarded = Math.max(0, size + count - samples.length);
        start = (start + discarded) % samples.length;
        size -= discarded;
        for (int i = offset; i < input.length; i++) {
            samples[(start + size) % samples.length] = input[i];
            size++;
        }
    }

    /** Fills the output immediately, padding missing samples with silence. */
    public synchronized void read(ByteBuffer output) {
        if ((output.remaining() & 1) != 0) throw new IllegalArgumentException("PCM output must contain whole samples");
        while (output.remaining() >= Short.BYTES) {
            short sample = 0;
            if (size > 0) {
                sample = samples[start];
                start = (start + 1) % samples.length;
                size--;
            }
            output.putShort(sample);
        }
    }

    public synchronized int queuedSamples() {
        return size;
    }

    public synchronized void clear() {
        start = 0;
        size = 0;
    }

    public synchronized boolean isClosed() {
        return closed;
    }

    @Override
    public synchronized void close() {
        closed = true;
        size = 0;
    }
}
