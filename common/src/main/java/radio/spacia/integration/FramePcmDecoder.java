package radio.spacia.integration;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import radio.spacia.client.audio.PcmBuffer;
import radio.spacia.client.audio.PcmTimeline;
import radio.spacia.codecs.OpusCodec;
import radio.spacia.media.OpusFrame;

/** Worker-confined station decoder; resets PCM when the publication changes. */
public final class FramePcmDecoder implements AutoCloseable {
    private final PcmBuffer buffer;
    private final PcmTimeline timeline;
    private final Set<UUID> retiredEpochs = new HashSet<>();
    private UUID epoch;
    private long sequence = -1;
    private int channels;
    private OpusCodec.Decoder decoder;
    private boolean closed;

    public FramePcmDecoder(PcmBuffer output) {
        buffer = java.util.Objects.requireNonNull(output); timeline = null;
    }

    public FramePcmDecoder(PcmTimeline output) {
        timeline = java.util.Objects.requireNonNull(output); buffer = null;
    }

    public boolean accept(OpusFrame frame) {
        if (closed) throw new IllegalStateException("Playback decoder is closed");
        if (retiredEpochs.contains(frame.epoch())) return false;
        if (!frame.epoch().equals(epoch)) {
            if (epoch != null) {
                // A runaway source must reconnect instead of retaining unlimited generation history.
                if (retiredEpochs.size() == 64) throw new IllegalStateException("Too many publication changes");
                retiredEpochs.add(epoch);
            }
            if (decoder != null) decoder.close();
            decoder = new OpusCodec.Decoder(frame.channels());
            channels = frame.channels(); epoch = frame.epoch(); sequence = -1;
            if (timeline != null) timeline.clear(); else buffer.clear();
        }
        if (frame.sequence() <= sequence) return false;
        if (frame.channels() != channels) throw new IllegalArgumentException("Codec changed within publication");
        short[] pcm = decoder.decode(frame.data());
        if (timeline != null) timeline.offer(pcm, frame.sampleTime(), channels);
        else if (channels == 2) {
            short[] mono = new short[pcm.length / 2];
            for (int i = 0; i < mono.length; i++) mono[i] = (short)((pcm[2 * i] + pcm[2 * i + 1]) / 2);
            buffer.offer(mono);
        } else buffer.offer(pcm);
        sequence = frame.sequence();
        return true;
    }

    @Override public void close() {
        closed = true;
        if (decoder != null) { decoder.close(); decoder = null; }
        retiredEpochs.clear();
    }
}
