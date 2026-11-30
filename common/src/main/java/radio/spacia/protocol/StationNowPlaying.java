package radio.spacia.protocol;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Track text for one subscribed station; an empty title clears previous metadata. */
public record StationNowPlaying(UUID station, String title) implements CustomPacketPayload {
    public static final int MAX_TITLE_LENGTH = 256;
    public static final Type<StationNowPlaying> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio", "now_playing"));
    public static final StreamCodec<FriendlyByteBuf, StationNowPlaying> CODEC = CustomPacketPayload.codec(StationNowPlaying::write, StationNowPlaying::read);

    public StationNowPlaying {
        Objects.requireNonNull(station); Objects.requireNonNull(title);
        if (title.length() > MAX_TITLE_LENGTH) throw new IllegalArgumentException("Track title is too long");
        for (int i = 0; i < title.length(); i++) {
            char character = title.charAt(i);
            if (Character.isISOControl(character) || character == '§') throw new IllegalArgumentException("Expected plain single-line track text");
        }
    }

    private void write(FriendlyByteBuf buffer) { buffer.writeUUID(station).writeUtf(title, MAX_TITLE_LENGTH); }
    private static StationNowPlaying read(FriendlyByteBuf buffer) { return new StationNowPlaying(buffer.readUUID(), buffer.readUtf(MAX_TITLE_LENGTH)); }
    @Override public Type<StationNowPlaying> type() { return TYPE; }
}
