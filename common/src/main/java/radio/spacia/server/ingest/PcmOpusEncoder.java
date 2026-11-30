package radio.spacia.server.ingest;

import java.io.IOException;
import java.util.UUID;
import java.util.function.Consumer;
import radio.spacia.codecs.OpusCodec;
import radio.spacia.media.OpusFrame;

/** Resamples decoded PCM into a single 48 kHz, 20 ms station timeline. */
final class PcmOpusEncoder implements AutoCloseable {
    private final Consumer<OpusFrame> output;
    private final OpusCodec.Encoder encoder;
    private final int rate, channels;
    private final short[] frame, previous;
    private final UUID epoch = UUID.randomUUID();
    private long inputIndex = -1, outputIndex, sequence;
    private int fill;

    PcmOpusEncoder(int rate, int channels, Consumer<OpusFrame> output) throws IOException {
        if (rate < 8000 || rate > 48000 || channels < 1 || channels > 2)
            throw new IOException("Audio requires mono or stereo PCM at 8 to 48 kHz");
        this.rate = rate; this.channels = channels; this.output = output;
        encoder = new OpusCodec.Encoder(channels, 96000);
        frame = new short[960 * channels]; previous = new short[channels];
    }

    void accept(short[] pcm, int length, int rate, int channels) throws IOException {
        if (this.rate != rate || this.channels != channels) throw new IOException("Audio format changed during playback");
        for (int offset = 0; offset < length; offset += channels) {
            inputIndex++;
            if (inputIndex == 0) System.arraycopy(pcm, offset, previous, 0, channels);
            while (outputIndex * rate <= inputIndex * 48000L) {
                double fraction = inputIndex == 0 ? 1 : (outputIndex * rate - (inputIndex - 1) * 48000L) / 48000.0;
                for (int c = 0; c < channels; c++) frame[fill++] = (short)Math.round(previous[c] + (pcm[offset + c] - previous[c]) * fraction);
                outputIndex++;
                if (fill == frame.length) {
                    output.accept(new OpusFrame(epoch, sequence, sequence * 960, channels, encoder.encode(frame)));
                    sequence++; fill = 0;
                }
            }
            System.arraycopy(pcm, offset, previous, 0, channels);
        }
    }

    // A finite source can leave at most 19.98 ms; cancellation never pads silence.
    @Override public void close() { encoder.close(); }
}
