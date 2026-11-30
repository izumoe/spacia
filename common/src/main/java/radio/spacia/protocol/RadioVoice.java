package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import radio.spacia.radio.SpeakerChannel;

public record RadioVoice(UUID radio, UUID station, double x, double y, double z, int volume, int direction, SpeakerChannel channel, int tilt) implements CustomPacketPayload {
    public static final Type<RadioVoice> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "voice"));
    public static final StreamCodec<FriendlyByteBuf, RadioVoice> CODEC = CustomPacketPayload.codec(RadioVoice::write, RadioVoice::read);

    public RadioVoice {
        Objects.requireNonNull(radio); Objects.requireNonNull(station); Objects.requireNonNull(channel); RadioPackets.checkVolume(volume);
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || direction < -1 || direction > 15) {
            throw new IllegalArgumentException("Invalid radio position or direction");
        }
        if (tilt < -2 || tilt > 2) throw new IllegalArgumentException("Invalid wall speaker tilt");
    }
    private void write(FriendlyByteBuf buffer) {
        buffer.writeUUID(radio).writeUUID(station).writeDouble(x).writeDouble(y).writeDouble(z).writeVarInt(volume).writeByte(direction).writeByte(channel.id()).writeByte(tilt);
    }
    private static RadioVoice read(FriendlyByteBuf buffer) {
        return new RadioVoice(buffer.readUUID(), buffer.readUUID(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble(),
                buffer.readVarInt(), buffer.readByte(), SpeakerChannel.fromId(buffer.readUnsignedByte()), buffer.readByte());
    }
    @Override public Type<RadioVoice> type() { return TYPE; }
}
