package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Requests fresh media credentials through the authenticated game connection. */
public record StationRetry(UUID station) implements CustomPacketPayload {
    public static final Type<StationRetry> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "station_retry"));
    public static final StreamCodec<FriendlyByteBuf, StationRetry> CODEC = CustomPacketPayload.codec(StationRetry::write, StationRetry::read);

    public StationRetry { Objects.requireNonNull(station); }
    private void write(FriendlyByteBuf buffer) { buffer.writeUUID(station); }
    private static StationRetry read(FriendlyByteBuf buffer) { return new StationRetry(buffer.readUUID()); }
    @Override public Type<StationRetry> type() { return TYPE; }
}
