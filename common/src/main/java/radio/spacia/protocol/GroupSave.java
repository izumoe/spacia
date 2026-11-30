package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record GroupSave(BlockPos pos, UUID radio, UUID id, String name) implements CustomPacketPayload {
    public static final Type<GroupSave> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "group_save"));
    public static final StreamCodec<FriendlyByteBuf, GroupSave> CODEC = CustomPacketPayload.codec(GroupSave::write, GroupSave::read);

    public GroupSave {
        pos = pos.immutable(); Objects.requireNonNull(radio); Objects.requireNonNull(name);
        if (name.length() > 48) throw new IllegalArgumentException("Group name too long");
    }
    private void write(FriendlyByteBuf buffer) {
        buffer.writeBlockPos(pos).writeUUID(radio); RadioPackets.writeOptionalId(buffer, id); buffer.writeUtf(name, 48);
    }
    private static GroupSave read(FriendlyByteBuf buffer) { return new GroupSave(buffer.readBlockPos(), buffer.readUUID(), RadioPackets.readOptionalId(buffer), buffer.readUtf(48)); }
    @Override public Type<GroupSave> type() { return TYPE; }
}
