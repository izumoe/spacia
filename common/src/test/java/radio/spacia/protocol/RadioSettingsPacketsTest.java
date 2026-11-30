package radio.spacia.protocol;

import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RadioSettingsPacketsTest {
    @Test
    void rangeAndStationBudgetRoundTripAtTheirBounds() {
        for (int range : new int[]{4, 48, 128}) for (int stations : new int[]{1, 4, 16}) {
            var value = new RadioAudioSettings(range, stations);
            var buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                RadioAudioSettings.CODEC.encode(buffer, value);
                assertEquals(value, RadioAudioSettings.CODEC.decode(buffer));
                assertEquals(0, buffer.readableBytes());
            } finally { buffer.release(); }
        }
        for (int invalid : new int[]{Integer.MIN_VALUE, 0, 3, 129, Integer.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> new RadioAudioSettings(invalid, 4));
        }
        for (int invalid : new int[]{-1, 0, 17, Integer.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> new RadioAudioSettings(48, invalid));
        }
    }

    @Test
    void statusesRoundTripWithoutStreamAddressesOrErrorDetails() {
        UUID station = UUID.randomUUID();
        for (var status : PlaybackStatus.values()) {
            var value = new StationStatus(station, status);
            var buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                StationStatus.CODEC.encode(buffer, value);
                assertEquals(17, buffer.readableBytes());
                assertEquals(value, StationStatus.CODEC.decode(buffer));
            } finally { buffer.release(); }
        }
        assertThrows(NullPointerException.class, () -> new StationStatus(station, null));
        assertThrows(NullPointerException.class, () -> new StationStatus(null, PlaybackStatus.CONNECTING));
    }

    @Test
    void malformedWireValuesAreRejected() {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeVarInt(48).writeVarInt(17);
            assertThrows(IllegalArgumentException.class, () -> RadioAudioSettings.CODEC.decode(buffer));
            buffer.clear();
            buffer.writeUUID(UUID.randomUUID()).writeByte(255);
            assertThrows(IllegalArgumentException.class, () -> StationStatus.CODEC.decode(buffer));
        } finally { buffer.release(); }
    }
}
