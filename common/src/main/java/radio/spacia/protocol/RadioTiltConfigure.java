package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record RadioTiltConfigure(BlockPos pos, UUID radio, int tilt) implements CustomPacketPayload {
    public static final Type<RadioTiltConfigure> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "tilt_configure"));
    public static final StreamCodec<FriendlyByteBuf, RadioTiltConfigure> CODEC = CustomPacketPayload.codec(RadioTiltConfigure::write, RadioTiltConfigure::read);

    public RadioTiltConfigure {
        pos = pos.immutable(); Objects.requireNonNull(radio);
        if (tilt < -2 || tilt > 2) throw new IllegalArgumentException("Invalid wall speaker tilt");
    }
    private void write(FriendlyByteBuf buffer) { buffer.writeBlockPos(pos).writeUUID(radio).writeByte(tilt); }
    private static RadioTiltConfigure read(FriendlyByteBuf buffer) {
        return new RadioTiltConfigure(buffer.readBlockPos(), buffer.readUUID(), buffer.readByte());
    }
    @Override public Type<RadioTiltConfigure> type() { return TYPE; }
}
