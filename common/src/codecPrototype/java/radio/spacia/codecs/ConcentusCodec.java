package radio.spacia.codecs;

import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusDecoder;
import io.github.jaredmdobson.concentus.OpusEncoder;
import io.github.jaredmdobson.concentus.OpusException;
import io.github.jaredmdobson.concentus.OpusPacketInfo;
import java.util.Arrays;
import java.util.Objects;

/** Isolated candidate for the existing 48 kHz, 20 ms mono/stereo codec contract. */
public final class ConcentusCodec {
    public static final int SAMPLES_PER_FRAME = 960;

    private static void channels(int channels) {
        if (channels < 1 || channels > 2) throw new IllegalArgumentException("Expected mono or stereo");
    }

    public static final class Encoder implements AutoCloseable {
        private final int channels;
        private OpusEncoder encoder;
        private byte[] encoded;

        public Encoder(int channels, int bitrate) { this(channels, bitrate, 10); }

        Encoder(int channels, int bitrate, int complexity) {
            channels(channels);
            if (bitrate < 6000 || bitrate > 128000) throw new IllegalArgumentException("Unsupported Opus bitrate");
            if (complexity < 0 || complexity > 10) throw new IllegalArgumentException("Invalid encoder complexity");
            this.channels = channels;
            try { encoder = new OpusEncoder(48000, channels, OpusApplication.OPUS_APPLICATION_AUDIO); }
            catch (OpusException failure) { throw new IllegalStateException("Cannot initialize Concentus encoder", failure); }
            encoder.setBitrate(bitrate);
            encoder.setComplexity(complexity);
            encoder.setUseVBR(true);
            encoder.setUseConstrainedVBR(true);
            encoder.setEnableAnalysis(true);
            encoded = new byte[1275];
        }

        public byte[] encode(short[] samples) {
            if (encoder == null) throw new IllegalStateException("Encoder is closed");
            Objects.requireNonNull(samples);
            if (samples.length != SAMPLES_PER_FRAME * channels) throw new IllegalArgumentException("Expected one 20 ms frame");
            try {
                int size = encoder.encode(samples, 0, SAMPLES_PER_FRAME, encoded, 0, encoded.length);
                return Arrays.copyOf(encoded, size);
            } catch (OpusException failure) { throw new IllegalStateException("Concentus encode failed", failure); }
        }

        @Override public void close() { encoder = null; encoded = null; }
    }

    public static final class Decoder implements AutoCloseable {
        private final int channels;
        private OpusDecoder decoder;
        private short[] pcm;

        public Decoder(int channels) {
            channels(channels);
            this.channels = channels;
            try { decoder = new OpusDecoder(48000, channels); }
            catch (OpusException failure) { throw new IllegalStateException("Cannot initialize Concentus decoder", failure); }
            pcm = new short[SAMPLES_PER_FRAME * channels];
        }

        public short[] decode(byte[] data) {
            if (decoder == null) throw new IllegalStateException("Decoder is closed");
            Objects.requireNonNull(data);
            if (data.length == 0 || data.length > 1275) throw new IllegalArgumentException("Invalid Opus packet size");
            if (OpusPacketInfo.getNumSamples(data, 0, data.length, 48000) != SAMPLES_PER_FRAME) {
                throw new IllegalArgumentException("Expected a 20 ms Opus packet");
            }
            try {
                int count = decoder.decode(data, 0, data.length, pcm, 0, SAMPLES_PER_FRAME, false);
                if (count != SAMPLES_PER_FRAME) throw new IllegalArgumentException("Expected a 20 ms Opus packet");
                return Arrays.copyOf(pcm, count * channels);
            } catch (OpusException | IndexOutOfBoundsException failure) { throw new IllegalArgumentException("Invalid Opus packet", failure); }
        }

        @Override public void close() { decoder = null; pcm = null; }
    }

    private ConcentusCodec() {}
}
