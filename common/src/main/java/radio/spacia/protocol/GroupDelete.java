package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record GroupDelete(BlockPos pos, UUID radio, UUID id) implements CustomPacketPayload {
    public static final Type<GroupDelete> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "group_delete"));
    public static final StreamCodec<FriendlyByteBuf, GroupDelete> CODEC = CustomPacketPayload.codec(GroupDelete::write, GroupDelete::read);

    public GroupDelete { pos = pos.immutable(); Objects.requireNonNull(radio); Objects.requireNonNull(id); }
    private void write(FriendlyByteBuf buffer) { buffer.writeBlockPos(pos).writeUUID(radio).writeUUID(id); }
    private static GroupDelete read(FriendlyByteBuf buffer) { return new GroupDelete(buffer.readBlockPos(), buffer.readUUID(), buffer.readUUID()); }
    @Override public Type<GroupDelete> type() { return TYPE; }
}
