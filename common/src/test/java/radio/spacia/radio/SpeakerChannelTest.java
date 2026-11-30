package radio.spacia.radio;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SpeakerChannelTest {
    @Test void channelIdsRemainStableAcrossStorageAndNetwork() {
        assertEquals(0, SpeakerChannel.MONO.id());
        assertEquals(1, SpeakerChannel.LEFT.id());
        assertEquals(2, SpeakerChannel.RIGHT.id());
        for (var channel : SpeakerChannel.values()) assertSame(channel, SpeakerChannel.fromId(channel.id()));
    }

    @Test void rejectsIdsOutsideTheDefinedChannels() {
        for (int id : new int[]{-1, 3, 255, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> SpeakerChannel.fromId(id));
        }
    }
}
