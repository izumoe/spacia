package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record RadioGain(UUID radio, int volume) implements CustomPacketPayload {
    public static final Type<RadioGain> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "gain"));
    public static final StreamCodec<FriendlyByteBuf, RadioGain> CODEC = CustomPacketPayload.codec(RadioGain::write, RadioGain::read);

    public RadioGain { Objects.requireNonNull(radio); RadioPackets.checkVolume(volume); }
    private void write(FriendlyByteBuf buffer) { buffer.writeUUID(radio).writeVarInt(volume); }
    private static RadioGain read(FriendlyByteBuf buffer) { return new RadioGain(buffer.readUUID(), buffer.readVarInt()); }
    @Override public Type<RadioGain> type() { return TYPE; }
}
