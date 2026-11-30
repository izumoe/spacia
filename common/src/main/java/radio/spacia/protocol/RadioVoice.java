package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record RadioVoice(RadioBootstrap bootstrap, UUID radio, int volume) implements CustomPacketPayload {
    public static final Type<RadioVoice> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "voice"));
    public static final StreamCodec<FriendlyByteBuf, RadioVoice> CODEC = CustomPacketPayload.codec(RadioVoice::write, RadioVoice::read);

    public RadioVoice { Objects.requireNonNull(bootstrap); Objects.requireNonNull(radio); RadioPackets.checkVolume(volume); }
    private void write(FriendlyByteBuf buffer) {
        RadioBootstrap.CODEC.encode(buffer, bootstrap);
        buffer.writeUUID(radio).writeVarInt(volume);
    }
    private static RadioVoice read(FriendlyByteBuf buffer) { return new RadioVoice(RadioBootstrap.CODEC.decode(buffer), buffer.readUUID(), buffer.readVarInt()); }
    @Override public Type<RadioVoice> type() { return TYPE; }
}
