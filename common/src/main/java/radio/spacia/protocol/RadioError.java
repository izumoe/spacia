package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record RadioError(UUID radio, String key) implements CustomPacketPayload {
    public static final Type<RadioError> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "error"));
    public static final StreamCodec<FriendlyByteBuf, RadioError> CODEC = CustomPacketPayload.codec(RadioError::write, RadioError::read);

    public RadioError {
        Objects.requireNonNull(radio); Objects.requireNonNull(key);
        if (key.length() > 48 || !key.matches("[a-z_]+")) throw new IllegalArgumentException("Invalid radio error");
    }
    private void write(FriendlyByteBuf buffer) { buffer.writeUUID(radio).writeUtf(key, 48); }
    private static RadioError read(FriendlyByteBuf buffer) { return new RadioError(buffer.readUUID(), buffer.readUtf(48)); }
    @Override public Type<RadioError> type() { return TYPE; }
}
