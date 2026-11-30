package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record StationSilence(UUID station) implements CustomPacketPayload {
    public static final Type<StationSilence> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "station_silence"));
    public static final StreamCodec<FriendlyByteBuf, StationSilence> CODEC = CustomPacketPayload.codec(StationSilence::write, StationSilence::read);

    public StationSilence { Objects.requireNonNull(station); }
    private void write(FriendlyByteBuf buffer) { buffer.writeUUID(station); }
    private static StationSilence read(FriendlyByteBuf buffer) { return new StationSilence(buffer.readUUID()); }
    @Override public Type<StationSilence> type() { return TYPE; }
}
