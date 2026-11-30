package radio.spacia.media;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OpusFrameTest {
    private final UUID epoch = UUID.randomUUID();

    @Test
    void ownsItsEncodedData() {
        byte[] input = {1, 2, 3};
        OpusFrame frame = new OpusFrame(epoch, 0, 0, 2, input);
        input[0] = 9;
        frame.data()[1] = 8;
        assertArrayEquals(new byte[]{1, 2, 3}, frame.data());
    }

    @Test
    void rejectsInvalidMediaMetadataAndPacketSizes() {
        assertThrows(NullPointerException.class, () -> new OpusFrame(null, 0, 0, 1, new byte[]{1}));
        assertThrows(IllegalArgumentException.class, () -> new OpusFrame(epoch, -1, 0, 1, new byte[]{1}));
        assertThrows(IllegalArgumentException.class, () -> new OpusFrame(epoch, 0, -1, 1, new byte[]{1}));
        for (int channels : new int[]{0, 3}) {
            assertThrows(IllegalArgumentException.class, () -> new OpusFrame(epoch, 0, 0, channels, new byte[]{1}));
        }
        assertThrows(IllegalArgumentException.class, () -> new OpusFrame(epoch, 0, 0, 1, new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> new OpusFrame(epoch, 0, 0, 1, new byte[1276]));
        assertDoesNotThrow(() -> new OpusFrame(epoch, Long.MAX_VALUE, Long.MAX_VALUE, 2, new byte[1275]));
    }
}
