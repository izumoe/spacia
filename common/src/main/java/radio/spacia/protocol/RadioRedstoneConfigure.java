package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record RadioRedstoneConfigure(BlockPos pos, UUID radio, boolean redstone) implements CustomPacketPayload {
    public static final Type<RadioRedstoneConfigure> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "redstone_configure"));
    public static final StreamCodec<FriendlyByteBuf, RadioRedstoneConfigure> CODEC = CustomPacketPayload.codec(RadioRedstoneConfigure::write, RadioRedstoneConfigure::read);

    public RadioRedstoneConfigure { pos = pos.immutable(); Objects.requireNonNull(radio); }
    private void write(FriendlyByteBuf buffer) { buffer.writeBlockPos(pos).writeUUID(radio).writeBoolean(redstone); }
    private static RadioRedstoneConfigure read(FriendlyByteBuf buffer) {
        return new RadioRedstoneConfigure(buffer.readBlockPos(), buffer.readUUID(), buffer.readBoolean());
    }
    @Override public Type<RadioRedstoneConfigure> type() { return TYPE; }
}
