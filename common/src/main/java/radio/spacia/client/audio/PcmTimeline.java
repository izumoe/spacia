package radio.spacia.client.audio;

import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.function.LongSupplier;
import radio.spacia.radio.SpeakerChannel;

/** One bounded station history and playback clock, shared by independent emitter readers. */
public final class PcmTimeline implements AutoCloseable {
    private final short[] samples;
    private short[] right;
    private int channels;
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
    public synchronized void offer(short[] input, long sampleTime, int channels) {
        if (closed) throw new IllegalStateException("PCM timeline is closed");
        if ((channels != 1 && channels != 2) || input.length % channels != 0) throw new IllegalArgumentException("Invalid PCM channels");
        int frames = input.length / channels;
        if (sampleTime < 0 || sampleTime > Long.MAX_VALUE - frames) throw new IllegalArgumentException("Invalid media position");
        if (this.channels != 0 && this.channels != channels) throw new IllegalArgumentException("PCM channels changed within publication");
        if (input.length == 0) return;
        if (mediaOrigin < 0) mediaOrigin = sampleTime;
        long position = sampleTime - mediaOrigin;
        if (position < written) throw new IllegalArgumentException("Media position moved backwards");
        if (channels == 2 && right == null) right = new short[samples.length];
        this.channels = channels;
        long end = position + frames;
        long oldest = Math.max(0, end - samples.length);
        for (long i = Math.max(written, oldest); i < position; i++) {
            int index = (int)(i % samples.length);
            samples[index] = 0;
            if (channels == 2) right[index] = 0;
        }
        for (int i = Math.max(0, frames - samples.length); i < frames; i++) {
            int index = (int)((position + i) % samples.length);
            samples[index] = input[i * channels];
            if (channels == 2) right[index] = input[2 * i + 1];
        }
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

    public synchronized PcmInput openReader(SpeakerChannel channel) {
        if (closed || !armed) throw new IllegalStateException("PCM timeline is not ready");
        return new Reader(generation, Objects.requireNonNull(channel));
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
        mediaOrigin = -1; written = 0; channels = 0;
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
        private final SpeakerChannel channel;
        private boolean closed;
        private long next = -1;

        Reader(long epoch, SpeakerChannel channel) { this.epoch = epoch; this.channel = channel; }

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
                    if (next < written) {
                        int index = (int)(next % samples.length);
                        short sample = samples[index];
                        if (channels == 2) sample = switch (channel) {
                            case LEFT -> sample;
                            case RIGHT -> right[index];
                            case MONO -> (short)((sample + right[index]) / 2);
                        };
                        output.putShort(sample);
                    }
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
