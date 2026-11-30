package radio.spacia.client.audio;

import java.nio.ByteBuffer;

/** One emitter's nonblocking mono PCM read stream. */
public interface PcmInput extends AutoCloseable {
    void read(ByteBuffer output);
    boolean isClosed();
    @Override void close();
}
