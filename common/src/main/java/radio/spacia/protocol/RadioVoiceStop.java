package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record RadioVoiceStop(UUID radio) implements CustomPacketPayload {
    public static final Type<RadioVoiceStop> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "voice_stop"));
    public static final StreamCodec<FriendlyByteBuf, RadioVoiceStop> CODEC = CustomPacketPayload.codec(RadioVoiceStop::write, RadioVoiceStop::read);

    public RadioVoiceStop { Objects.requireNonNull(radio); }
    private void write(FriendlyByteBuf buffer) { buffer.writeUUID(radio); }
    private static RadioVoiceStop read(FriendlyByteBuf buffer) { return new RadioVoiceStop(buffer.readUUID()); }
    @Override public Type<RadioVoiceStop> type() { return TYPE; }
}
