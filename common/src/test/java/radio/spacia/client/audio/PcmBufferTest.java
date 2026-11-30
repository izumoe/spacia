package radio.spacia.client.audio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PcmBufferTest {
    @Test
    void preservesSamplesAndPadsAnUnderrunWithSilence() {
        PcmBuffer buffer = new PcmBuffer(4);
        buffer.offer(new short[]{12, -34});
        ByteBuffer output = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder());
        buffer.read(output);
        output.flip();
        assertArrayEquals(new short[]{12, -34, 0, 0}, samples(output));
        assertEquals(0, buffer.queuedSamples());
    }

    @Test
    void overflowKeepsTheNewestAudioWithinCapacity() {
        PcmBuffer buffer = new PcmBuffer(4);
        buffer.offer(new short[]{1, 2, 3});
        buffer.offer(new short[]{4, 5, 6});
        assertEquals(4, buffer.queuedSamples());
        ByteBuffer output = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder());
        buffer.read(output);
        output.flip();
        assertArrayEquals(new short[]{3, 4, 5, 6}, samples(output));
    }

    @Test
    void oversizedInputRetainsOnlyItsNewestSamples() {
        PcmBuffer buffer = new PcmBuffer(2);
        buffer.offer(new short[]{1, 2, 3, 4});
        ByteBuffer output = ByteBuffer.allocate(4).order(ByteOrder.nativeOrder());
        buffer.read(output);
        output.flip();
        assertArrayEquals(new short[]{3, 4}, samples(output));
    }

    @Test
    void closeDiscardsAudioAndRejectsFurtherOffers() {
        PcmBuffer buffer = new PcmBuffer(2);
        buffer.offer(new short[]{3});
        buffer.close();
        buffer.close();
        assertThrows(IllegalStateException.class, () -> buffer.offer(new short[]{9}));
        assertEquals(0, buffer.queuedSamples());
        assertTrue(buffer.isClosed());
    }

    @Test
    void clearDropsOldEpochAndKeepsTheBufferUsable() {
        PcmBuffer buffer = new PcmBuffer(2);
        buffer.offer(new short[]{3, 4});
        buffer.clear();
        assertEquals(0, buffer.queuedSamples());
        assertFalse(buffer.isClosed());
        buffer.offer(new short[]{9});
        ByteBuffer output = ByteBuffer.allocate(4).order(ByteOrder.nativeOrder());
        buffer.read(output);
        output.flip();
        assertArrayEquals(new short[]{9, 0}, samples(output));
    }

    @Test
    void rejectsInvalidCapacityAndUnalignedReads() {
        assertThrows(IllegalArgumentException.class, () -> new PcmBuffer(0));
        assertThrows(IllegalArgumentException.class, () -> new PcmBuffer(1).read(ByteBuffer.allocate(1)));
    }

    private static short[] samples(ByteBuffer buffer) {
        short[] samples = new short[buffer.remaining() / 2];
        buffer.asShortBuffer().get(samples);
        return samples;
    }
}
