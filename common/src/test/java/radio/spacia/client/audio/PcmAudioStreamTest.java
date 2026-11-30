package radio.spacia.client.audio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PcmAudioStreamTest {
    @Test
    void suppliesMono48kPcmWithoutWaitingForAProducer() throws Exception {
        PcmBuffer buffer = new PcmBuffer(4);
        buffer.offer(new short[]{17, -8});
        PcmAudioStream stream = new PcmAudioStream(buffer);
        ByteBuffer output = stream.read(8).order(ByteOrder.nativeOrder());
        assertTrue(output.isDirect());
        assertEquals(17, output.getShort());
        assertEquals(-8, output.getShort());
        assertEquals(0, output.getShort());
        assertEquals(0, output.getShort());
        assertEquals(48000, stream.getFormat().getSampleRate());
        assertEquals(1, stream.getFormat().getChannels());
        stream.close();
        assertThrows(IllegalStateException.class, () -> buffer.offer(new short[]{1}));
    }

    @Test
    void capsReadsAndDoesNotKeepPlayingAfterClose() throws Exception {
        PcmAudioStream stream = new PcmAudioStream(new PcmBuffer(4));
        assertEquals(9600, stream.read(96000).remaining());
        assertThrows(IllegalArgumentException.class, () -> stream.read(3));
        stream.close();
        assertNull(stream.read(9600));
    }
}
