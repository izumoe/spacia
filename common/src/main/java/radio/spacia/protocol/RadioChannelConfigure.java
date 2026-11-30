package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import radio.spacia.radio.SpeakerChannel;

public record RadioChannelConfigure(BlockPos pos, UUID radio, SpeakerChannel channel) implements CustomPacketPayload {
    public static final Type<RadioChannelConfigure> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "channel_configure"));
    public static final StreamCodec<FriendlyByteBuf, RadioChannelConfigure> CODEC = CustomPacketPayload.codec(RadioChannelConfigure::write, RadioChannelConfigure::read);

    public RadioChannelConfigure {
        pos = pos.immutable(); Objects.requireNonNull(radio); Objects.requireNonNull(channel);
    }
    private void write(FriendlyByteBuf buffer) {
        buffer.writeBlockPos(pos).writeUUID(radio).writeByte(channel.id());
    }
    private static RadioChannelConfigure read(FriendlyByteBuf buffer) {
        return new RadioChannelConfigure(buffer.readBlockPos(), buffer.readUUID(), SpeakerChannel.fromId(buffer.readUnsignedByte()));
    }
    @Override public Type<RadioChannelConfigure> type() { return TYPE; }
}
