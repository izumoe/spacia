package radio.spacia.protocol;

import java.util.Objects;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record StationPlayback(RadioBootstrap bootstrap) implements CustomPacketPayload {
    public static final Type<StationPlayback> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "station_playback"));
    public static final StreamCodec<FriendlyByteBuf, StationPlayback> CODEC = CustomPacketPayload.codec(
            (packet, buffer) -> RadioBootstrap.CODEC.encode(buffer, packet.bootstrap()), buffer -> new StationPlayback(RadioBootstrap.CODEC.decode(buffer)));

    public StationPlayback { Objects.requireNonNull(bootstrap); }
    @Override public Type<StationPlayback> type() { return TYPE; }
}
