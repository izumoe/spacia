package radio.spacia.protocol;

import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;

final class RadioPackets {
    static UUID readOptionalId(FriendlyByteBuf buffer) {
        return buffer.readBoolean() ? buffer.readUUID() : null;
    }

    static void writeOptionalId(FriendlyByteBuf buffer, UUID id) {
        buffer.writeBoolean(id != null);
        if (id != null) buffer.writeUUID(id);
    }

    static void checkVolume(int volume) {
        if (volume < 0 || volume > 100) throw new IllegalArgumentException("Invalid radio volume");
    }

    private RadioPackets() {}
}
