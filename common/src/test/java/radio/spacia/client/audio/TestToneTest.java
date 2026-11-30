package radio.spacia.client.audio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TestToneTest {
    @Test
    void producesContinuousBoundedPcmAndStopsAfterItsBufferCloses() {
        PcmBuffer buffer = new PcmBuffer(1920);
        TestTone tone = new TestTone(buffer);
        tone.run();
        tone.run();
        assertEquals(1920, buffer.queuedSamples());
        ByteBuffer output = ByteBuffer.allocate(3840).order(ByteOrder.nativeOrder());
        buffer.read(output);
        output.flip();
        int maximum = 0;
        int previous = output.getShort();
        while (output.hasRemaining()) {
            int sample = output.getShort();
            maximum = Math.max(maximum, Math.abs(sample));
            assertTrue(Math.abs(sample - previous) < 500, "the repeating tone must not click at chunk boundaries");
            previous = sample;
        }
        assertTrue(maximum >= 8000 && maximum <= 8192);
        buffer.close();
        assertDoesNotThrow(tone::run);
    }
}
