package radio.spacia.protocol;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record RadioAudioSettings(int range, int maxStations) implements CustomPacketPayload {
    public static final Type<RadioAudioSettings> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "audio_settings"));
    public static final StreamCodec<FriendlyByteBuf, RadioAudioSettings> CODEC = CustomPacketPayload.codec(RadioAudioSettings::write, RadioAudioSettings::read);

    public RadioAudioSettings {
        if (range < 4 || range > 128 || maxStations < 1 || maxStations > 16) throw new IllegalArgumentException("Invalid radio audio settings");
    }
    private void write(FriendlyByteBuf buffer) { buffer.writeVarInt(range).writeVarInt(maxStations); }
    private static RadioAudioSettings read(FriendlyByteBuf buffer) { return new RadioAudioSettings(buffer.readVarInt(), buffer.readVarInt()); }
    @Override public Type<RadioAudioSettings> type() { return TYPE; }
}
