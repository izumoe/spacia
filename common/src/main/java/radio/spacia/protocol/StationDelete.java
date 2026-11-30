package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record StationDelete(BlockPos pos, UUID radio, UUID id) implements CustomPacketPayload {
    public static final Type<StationDelete> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "station_delete"));
    public static final StreamCodec<FriendlyByteBuf, StationDelete> CODEC = CustomPacketPayload.codec(StationDelete::write, StationDelete::read);

    public StationDelete { pos = pos.immutable(); Objects.requireNonNull(radio); Objects.requireNonNull(id); }
    private void write(FriendlyByteBuf buffer) { buffer.writeBlockPos(pos).writeUUID(radio).writeUUID(id); }
    private static StationDelete read(FriendlyByteBuf buffer) { return new StationDelete(buffer.readBlockPos(), buffer.readUUID(), buffer.readUUID()); }
    @Override public Type<StationDelete> type() { return TYPE; }
}
