package radio.spacia.codecs;

import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import static org.lwjgl.util.opus.Opus.*;

/** Thread-confined 48 kHz, 20 ms codec instances with deterministic native ownership. */
public final class OpusCodec {
    public static final int SAMPLES_PER_FRAME = 960;
    private static void channels(int channels) {
        if (channels < 1 || channels > 2) throw new IllegalArgumentException("Expected mono or stereo");
    }
    private static void success(int result) {
        if (result < 0) throw new IllegalStateException("Opus operation failed: " + result);
    }
    public static final class Encoder implements AutoCloseable {
        private long handle;
        private final int channels;
        private final ShortBuffer pcm;
        private final ByteBuffer encoded;
        public Encoder(int channels, int bitrate) {
            channels(channels);
            if (bitrate < 6000 || bitrate > 128000) throw new IllegalArgumentException("Unsupported Opus bitrate");
            this.channels = channels;
            try (var stack = MemoryStack.stackPush()) {
                var error = stack.mallocInt(1);
                handle = opus_encoder_create(48000, channels, OPUS_APPLICATION_AUDIO, error);
                success(error.get(0));
            }
            try { success(opus_encoder_ctl(handle, OPUS_SET_BITRATE(bitrate))); }
            catch (RuntimeException e) { opus_encoder_destroy(handle); handle = 0; throw e; }
            pcm = MemoryUtil.memAllocShort(960 * channels);
            encoded = MemoryUtil.memAlloc(1275);
        }
        public byte[] encode(short[] samples) {
            if (handle == 0) throw new IllegalStateException("Encoder is closed");
            if (samples.length != 960 * channels) throw new IllegalArgumentException("Expected one 20 ms frame");
            pcm.clear().put(samples).flip(); encoded.clear();
            int size = opus_encode(handle, pcm, 960, encoded);
            success(size);
            byte[] result = new byte[size]; encoded.get(result);
            return result;
        }
        @Override public void close() {
            if (handle != 0) { opus_encoder_destroy(handle); handle = 0; MemoryUtil.memFree(pcm); MemoryUtil.memFree(encoded); }
        }
    }
    public static final class Decoder implements AutoCloseable {
        private long handle;
        private final int channels;
        private final ShortBuffer pcm;
        private final ByteBuffer encoded;
        public Decoder(int channels) {
            channels(channels); this.channels = channels;
            try (var stack = MemoryStack.stackPush()) {
                var error = stack.mallocInt(1);
                handle = opus_decoder_create(48000, channels, error);
                success(error.get(0));
            }
            pcm = MemoryUtil.memAllocShort(960 * channels);
            encoded = MemoryUtil.memAlloc(1275);
        }
        public short[] decode(byte[] data) {
            if (handle == 0) throw new IllegalStateException("Decoder is closed");
            if (data.length == 0 || data.length > 1275) throw new IllegalArgumentException("Invalid Opus packet size");
            encoded.clear().put(data).flip(); pcm.clear();
            int count = opus_decode(handle, encoded, pcm, 960, 0);
            success(count);
            if (count != 960) throw new IllegalArgumentException("Expected a 20 ms Opus packet");
            short[] result = new short[count * channels]; pcm.get(result); return result;
        }
        @Override public void close() {
            if (handle != 0) { opus_decoder_destroy(handle); handle = 0; MemoryUtil.memFree(pcm); MemoryUtil.memFree(encoded); }
        }
    }
    private OpusCodec() {}
}
