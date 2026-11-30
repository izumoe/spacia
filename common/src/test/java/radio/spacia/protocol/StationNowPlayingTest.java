package radio.spacia.protocol;

import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class StationNowPlayingTest {
    @Test void roundTripsUnicodeTitlesClearsAndTheLengthBoundary() {
        UUID station = UUID.randomUUID();
        for (String title : new String[]{"", "Björk - Jóga", "🎧".repeat(128), "x".repeat(256)}) {
            var packet = new StationNowPlaying(station, title);
            var buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                StationNowPlaying.CODEC.encode(buffer, packet);
                assertEquals(packet, StationNowPlaying.CODEC.decode(buffer));
                assertEquals(0, buffer.readableBytes());
            } finally { buffer.release(); }
        }
    }

    @Test void rejectsMissingOversizedOrFormattedTitles() {
        UUID station = UUID.randomUUID();
        assertThrows(NullPointerException.class, () -> new StationNowPlaying(null, "Title"));
        assertThrows(NullPointerException.class, () -> new StationNowPlaying(station, null));
        for (String title : new String[]{"x".repeat(257), "first\nsecond", "first\rsecond", "hidden\u0000text", "§cTitle"}) {
            assertThrows(IllegalArgumentException.class, () -> new StationNowPlaying(station, title));
        }
    }

    @Test void rejectsOversizedAndTruncatedWireData() {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeUUID(UUID.randomUUID()).writeUtf("x".repeat(257));
            assertThrows(RuntimeException.class, () -> StationNowPlaying.CODEC.decode(buffer));
            buffer.clear();
            buffer.writeUUID(UUID.randomUUID()).writeVarInt(20).writeByte('x');
            assertThrows(RuntimeException.class, () -> StationNowPlaying.CODEC.decode(buffer));
            buffer.clear();
            buffer.writeUUID(UUID.randomUUID()).writeUtf("first\nsecond");
            assertThrows(IllegalArgumentException.class, () -> StationNowPlaying.CODEC.decode(buffer));
        } finally { buffer.release(); }
    }
}
