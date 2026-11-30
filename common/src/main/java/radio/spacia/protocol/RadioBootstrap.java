package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Private connection bootstrap delivered only through the player's game session. */
public record RadioBootstrap(String host, int port, byte[] fingerprint, byte[] token,
                             UUID station, double x, double y, double z) implements CustomPacketPayload {
    public static final Type<RadioBootstrap> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "bootstrap"));
    public static final StreamCodec<FriendlyByteBuf, RadioBootstrap> CODEC = CustomPacketPayload.codec(RadioBootstrap::write, RadioBootstrap::read);

    public RadioBootstrap {
        Objects.requireNonNull(host); Objects.requireNonNull(station);
        if (host.length() > 255 || port < 1 || port > 65535 || fingerprint.length != 32
                || token.length != 32 || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("Invalid radio bootstrap");
        }
        fingerprint = fingerprint.clone(); token = token.clone();
    }
    @Override public byte[] fingerprint() { return fingerprint.clone(); }
    @Override public byte[] token() { return token.clone(); }
    private void write(FriendlyByteBuf buffer) {
        buffer.writeUtf(host, 255).writeInt(port).writeByteArray(fingerprint).writeByteArray(token)
                .writeUUID(station).writeDouble(x).writeDouble(y).writeDouble(z);
    }
    private static RadioBootstrap read(FriendlyByteBuf buffer) {
        return new RadioBootstrap(buffer.readUtf(255), buffer.readInt(), buffer.readByteArray(32), buffer.readByteArray(32),
                buffer.readUUID(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
    }
    @Override public Type<RadioBootstrap> type() { return TYPE; }
}
