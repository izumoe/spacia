package radio.spacia.protocol;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record RadioStop() implements CustomPacketPayload {
    public static final Type<RadioStop> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "stop"));
    public static final StreamCodec<FriendlyByteBuf, RadioStop> CODEC = StreamCodec.unit(new RadioStop());
    @Override public Type<RadioStop> type() { return TYPE; }
}
