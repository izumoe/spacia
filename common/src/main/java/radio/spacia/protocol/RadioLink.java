package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record RadioLink(BlockPos pos, UUID radio, UUID group) implements CustomPacketPayload {
    public static final Type<RadioLink> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "link"));
    public static final StreamCodec<FriendlyByteBuf, RadioLink> CODEC = CustomPacketPayload.codec(RadioLink::write, RadioLink::read);

    public RadioLink { pos = pos.immutable(); Objects.requireNonNull(radio); }
    private void write(FriendlyByteBuf buffer) {
        buffer.writeBlockPos(pos).writeUUID(radio); RadioPackets.writeOptionalId(buffer, group);
    }
    private static RadioLink read(FriendlyByteBuf buffer) { return new RadioLink(buffer.readBlockPos(), buffer.readUUID(), RadioPackets.readOptionalId(buffer)); }
    @Override public Type<RadioLink> type() { return TYPE; }
}
