package radio.spacia.protocol;

import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RadioRedstoneConfigureTest {
    @Test
    void roundTripsBothModesAndCopiesMutablePositions() {
        var position = new BlockPos.MutableBlockPos(2, 101, -4);
        var radio = UUID.randomUUID();
        for (boolean controlled : new boolean[]{false, true}) {
            var packet = new RadioRedstoneConfigure(position, radio, controlled);
            position.set(12, 102, 8);
            assertEquals(new BlockPos(2, 101, -4), packet.pos());
            var buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                RadioRedstoneConfigure.CODEC.encode(buffer, packet);
                assertEquals(packet, RadioRedstoneConfigure.CODEC.decode(buffer));
                assertEquals(0, buffer.readableBytes());
            } finally { buffer.release(); }
            position.set(2, 101, -4);
        }
    }

    @Test
    void rejectsMissingIdentityOrPosition() {
        assertThrows(NullPointerException.class, () -> new RadioRedstoneConfigure(BlockPos.ZERO, null, true));
        assertThrows(NullPointerException.class, () -> new RadioRedstoneConfigure(null, UUID.randomUUID(), true));
    }
}
