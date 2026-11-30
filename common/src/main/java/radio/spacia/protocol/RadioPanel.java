package radio.spacia.protocol;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** A player's station picker; other owners' stream URLs never enter this packet. */
public record RadioPanel(BlockPos pos, UUID radio, UUID station, boolean enabled, int volume,
                         boolean editable, boolean open, List<StationInfo> stations) implements CustomPacketPayload {
    public static final Type<RadioPanel> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "panel"));
    public static final StreamCodec<FriendlyByteBuf, RadioPanel> CODEC = CustomPacketPayload.codec(RadioPanel::write, RadioPanel::read);

    public RadioPanel {
        pos = pos.immutable(); Objects.requireNonNull(radio); RadioPackets.checkVolume(volume);
        stations = List.copyOf(stations);
        if (stations.size() > 256) throw new IllegalArgumentException("Too many station rows");
    }
    private void write(FriendlyByteBuf buffer) {
        buffer.writeBlockPos(pos).writeUUID(radio);
        RadioPackets.writeStation(buffer, station);
        buffer.writeBoolean(enabled).writeVarInt(volume).writeBoolean(editable).writeBoolean(open).writeVarInt(stations.size());
        for (var station : stations) {
            buffer.writeUUID(station.id()).writeUtf(station.name(), 48).writeUtf(station.url(), 4096)
                    .writeBoolean(station.isPublic()).writeBoolean(station.mine());
        }
    }
    private static RadioPanel read(FriendlyByteBuf buffer) {
        BlockPos pos = buffer.readBlockPos(); UUID radio = buffer.readUUID(), station = RadioPackets.readStation(buffer);
        boolean enabled = buffer.readBoolean(); int volume = buffer.readVarInt();
        boolean editable = buffer.readBoolean(), open = buffer.readBoolean();
        int count = buffer.readVarInt();
        if (count < 0 || count > 256) throw new IllegalArgumentException("Too many station rows");
        var rows = new ArrayList<StationInfo>(count);
        for (int i = 0; i < count; i++) {
            rows.add(new StationInfo(buffer.readUUID(), buffer.readUtf(48), buffer.readUtf(4096), buffer.readBoolean(), buffer.readBoolean()));
        }
        return new RadioPanel(pos, radio, station, enabled, volume, editable, open, rows);
    }
    @Override public Type<RadioPanel> type() { return TYPE; }

    public record StationInfo(UUID id, String name, String url, boolean isPublic, boolean mine) {
        public StationInfo {
            Objects.requireNonNull(id); Objects.requireNonNull(name); Objects.requireNonNull(url);
            if (name.isBlank() || name.length() > 48 || url.length() > 4096 || !mine && (!isPublic || !url.isEmpty())) {
                throw new IllegalArgumentException("Invalid station row");
            }
        }
    }
}
