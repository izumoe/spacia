package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record StationStatus(UUID station, PlaybackStatus status) implements CustomPacketPayload {
    public static final Type<StationStatus> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "station_status"));
    public static final StreamCodec<FriendlyByteBuf, StationStatus> CODEC = CustomPacketPayload.codec(StationStatus::write, StationStatus::read);

    public StationStatus { Objects.requireNonNull(station); Objects.requireNonNull(status); }
    private void write(FriendlyByteBuf buffer) { buffer.writeUUID(station).writeByte(status.ordinal()); }
    private static StationStatus read(FriendlyByteBuf buffer) { return new StationStatus(buffer.readUUID(), PlaybackStatus.fromId(buffer.readUnsignedByte())); }
    @Override public Type<StationStatus> type() { return TYPE; }
}
