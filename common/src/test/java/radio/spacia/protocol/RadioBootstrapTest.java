package radio.spacia.protocol;

import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RadioBootstrapTest {
    @Test
    void roundTripsEndpointAndPrivateCapability() {
        var input = new RadioBootstrap("localhost", 25566, new byte[32], new byte[32], UUID.randomUUID(), 1, 2, 3);
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            RadioBootstrap.CODEC.encode(buffer, input);
            var output = RadioBootstrap.CODEC.decode(buffer);
            assertEquals(input.host(), output.host());
            assertEquals(input.station(), output.station());
            assertArrayEquals(input.fingerprint(), output.fingerprint());
            assertArrayEquals(input.token(), output.token());
            assertEquals(0, buffer.readableBytes());
        } finally { buffer.release(); }
    }

    @Test
    void rejectsInvalidEndpointsAndUnboundedCredentials() {
        assertThrows(IllegalArgumentException.class, () -> new RadioBootstrap("x", 0, new byte[32], new byte[32], UUID.randomUUID(), 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new RadioBootstrap("x", 1, new byte[31], new byte[32], UUID.randomUUID(), 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new RadioBootstrap("x", 1, new byte[32], new byte[65], UUID.randomUUID(), 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new RadioBootstrap("x", 1, new byte[32], new byte[32], UUID.randomUUID(), Double.NaN, 0, 0));
    }
}
