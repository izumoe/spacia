package radio.spacia.client.audio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.sounds.AudioStream;

/** Nonblocking adapter consumed by Minecraft's sound executor. */
public final class PcmAudioStream implements AudioStream {
    public static final int BUFFER_BYTES = 9600;
    private static final AudioFormat FORMAT = new AudioFormat(48000, 16, 1, true, false);
    private final PcmBuffer pcm;
    private final ByteBuffer output = ByteBuffer.allocateDirect(BUFFER_BYTES).order(ByteOrder.nativeOrder());
    private volatile boolean closed;
    private final OcclusionFilter filter = new OcclusionFilter();

    public PcmAudioStream(PcmBuffer pcm) {
        this.pcm = pcm;
    }

    @Override
    public AudioFormat getFormat() {
        return FORMAT;
    }

    @Override
    public ByteBuffer read(int expectedSize) {
        if (expectedSize <= 0 || (expectedSize & 1) != 0) throw new IllegalArgumentException("Expected whole PCM samples");
        if (isClosed()) return null;
        output.clear().limit(Math.min(expectedSize, BUFFER_BYTES));
        pcm.read(output);
        output.flip();
        filter.process(output);
        return output;
    }

    void setOcclusion(Occlusion occlusion) { filter.setOcclusion(occlusion); }

    public boolean isClosed() {
        return closed || pcm.isClosed();
    }

    @Override
    public void close() {
        closed = true;
        pcm.close();
    }
}
