package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record RadioConfigure(BlockPos pos, UUID radio, UUID station, boolean enabled, int volume) implements CustomPacketPayload {
    public static final Type<RadioConfigure> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "configure"));
    public static final StreamCodec<FriendlyByteBuf, RadioConfigure> CODEC = CustomPacketPayload.codec(RadioConfigure::write, RadioConfigure::read);

    public RadioConfigure {
        pos = pos.immutable(); Objects.requireNonNull(radio); RadioPackets.checkVolume(volume);
    }
    private void write(FriendlyByteBuf buffer) {
        buffer.writeBlockPos(pos).writeUUID(radio);
        RadioPackets.writeOptionalId(buffer, station);
        buffer.writeBoolean(enabled).writeVarInt(volume);
    }
    private static RadioConfigure read(FriendlyByteBuf buffer) {
        return new RadioConfigure(buffer.readBlockPos(), buffer.readUUID(), RadioPackets.readOptionalId(buffer), buffer.readBoolean(), buffer.readVarInt());
    }
    @Override public Type<RadioConfigure> type() { return TYPE; }
}
