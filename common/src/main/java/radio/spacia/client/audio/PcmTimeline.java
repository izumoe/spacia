package radio.spacia.client.audio;

import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.function.LongSupplier;

/** One bounded station history and playback clock, shared by independent emitter readers. */
public final class PcmTimeline implements AutoCloseable {
    private final short[] samples;
    private final LongSupplier clock;
    private long mediaOrigin = -1;
    private long written;
    private long generation;
    private boolean closed;
    private boolean armed;
    private int delay;
    private boolean anchored;
    private long anchorTime;
    private long anchorSample;
    private boolean paused;
    private long pausedAt;

    public PcmTimeline(int capacity) { this(capacity, System::nanoTime); }

    PcmTimeline(int capacity, LongSupplier clock) {
        if (capacity <= 0) throw new IllegalArgumentException("PCM capacity must be positive");
        samples = new short[capacity];
        this.clock = Objects.requireNonNull(clock);
    }

    /** Media positions preserve missing frames as silence without allocating gaps. */
    public synchronized void offer(short[] input, long sampleTime) {
        if (closed) throw new IllegalStateException("PCM timeline is closed");
        if (sampleTime < 0 || sampleTime > Long.MAX_VALUE - input.length) throw new IllegalArgumentException("Invalid media position");
        if (input.length == 0) return;
        if (mediaOrigin < 0) mediaOrigin = sampleTime;
        long position = sampleTime - mediaOrigin;
        if (position < written) throw new IllegalArgumentException("Media position moved backwards");
        long end = position + input.length;
        long oldest = Math.max(0, end - samples.length);
        for (long i = Math.max(written, oldest); i < position; i++) samples[(int)(i % samples.length)] = 0;
        for (int i = Math.max(0, input.length - samples.length); i < input.length; i++) samples[(int)((position + i) % samples.length)] = input[i];
        written = end;
        if (anchored && playbackPosition() < oldest) invalidateReaders();
    }

    /** Arms playback; its clock starts when Minecraft actually requests the first buffer. */
    public synchronized boolean start(int prebufferSamples) {
        if (prebufferSamples <= 0 || prebufferSamples > samples.length) throw new IllegalArgumentException("Invalid prebuffer size");
        if (closed || bufferedSamples() < prebufferSamples) return false;
        if (!armed) { delay = prebufferSamples; armed = true; }
        return true;
    }

    public synchronized PcmInput openReader() {
        if (closed || !armed) throw new IllegalStateException("PCM timeline is not ready");
        return new Reader(generation);
    }

    public synchronized int bufferedSamples() { return (int)Math.min(written, samples.length); }
    public synchronized long generation() { return generation; }
    public synchronized boolean isClosed() { return closed; }

    public synchronized void setPaused(boolean paused) {
        if (this.paused == paused) return;
        long now = clock.getAsLong();
        if (paused) pausedAt = now;
        else if (anchored) anchorTime += now - pausedAt;
        this.paused = paused;
    }

    public synchronized void clear() {
        mediaOrigin = -1; written = 0;
        invalidateReaders();
    }

    private void invalidateReaders() {
        generation++; armed = false; anchored = false;
    }

    private long playbackPosition() {
        long now = paused ? pausedAt : clock.getAsLong();
        if (!anchored) {
            anchorTime = now;
            anchorSample = Math.max(Math.max(0, written - samples.length), written - delay);
            anchored = true;
        }
        long elapsed = Math.max(0, now - anchorTime);
        return anchorSample + elapsed / 1_000_000_000 * 48000 + elapsed % 1_000_000_000 * 48000 / 1_000_000_000;
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true; clear();
    }

    private final class Reader implements PcmInput {
        private final long epoch;
        private boolean closed;
        private long next = -1;

        Reader(long epoch) { this.epoch = epoch; }

        @Override
        public void read(ByteBuffer output) {
            if ((output.remaining() & 1) != 0) throw new IllegalArgumentException("PCM output must contain whole samples");
            synchronized (PcmTimeline.this) {
                if (isClosed()) { while (output.hasRemaining()) output.putShort((short)0); return; }
                if (next < 0) next = playbackPosition();
                long oldest = Math.max(0, written - samples.length);
                next = Math.max(next, oldest);
                boolean underrun = false;
                while (output.hasRemaining()) {
                    if (next < written) output.putShort(samples[(int)(next % samples.length)]);
                    else { output.putShort((short)0); underrun = true; }
                    next++;
                }
                // Prefetched silence cannot be replaced in OpenAL; restart every emitter together.
                if (underrun) clear();
            }
        }

        @Override
        public boolean isClosed() {
            synchronized (PcmTimeline.this) { return closed || PcmTimeline.this.closed || epoch != generation; }
        }

        @Override
        public void close() { synchronized (PcmTimeline.this) { closed = true; } }
    }
}
