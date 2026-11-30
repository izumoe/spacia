package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record StationSave(BlockPos pos, UUID radio, UUID id, String name, String url, boolean isPublic) implements CustomPacketPayload {
    public static final Type<StationSave> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "station_save"));
    public static final StreamCodec<FriendlyByteBuf, StationSave> CODEC = CustomPacketPayload.codec(StationSave::write, StationSave::read);

    public StationSave {
        pos = pos.immutable(); Objects.requireNonNull(radio); Objects.requireNonNull(name); Objects.requireNonNull(url);
        if (name.length() > 48 || url.length() > 4096) throw new IllegalArgumentException("Station text too long");
    }
    private void write(FriendlyByteBuf buffer) {
        buffer.writeBlockPos(pos).writeUUID(radio);
        RadioPackets.writeOptionalId(buffer, id);
        buffer.writeUtf(name, 48).writeUtf(url, 4096).writeBoolean(isPublic);
    }
    private static StationSave read(FriendlyByteBuf buffer) {
        return new StationSave(buffer.readBlockPos(), buffer.readUUID(), RadioPackets.readOptionalId(buffer), buffer.readUtf(48), buffer.readUtf(4096), buffer.readBoolean());
    }
    @Override public Type<StationSave> type() { return TYPE; }
}
