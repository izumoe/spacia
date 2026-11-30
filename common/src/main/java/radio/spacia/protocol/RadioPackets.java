package radio.spacia.protocol;

import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;

final class RadioPackets {
    static UUID readStation(FriendlyByteBuf buffer) {
        return buffer.readBoolean() ? buffer.readUUID() : null;
    }

    static void writeStation(FriendlyByteBuf buffer, UUID station) {
        buffer.writeBoolean(station != null);
        if (station != null) buffer.writeUUID(station);
    }

    static void checkVolume(int volume) {
        if (volume < 0 || volume > 100) throw new IllegalArgumentException("Invalid radio volume");
    }

    private RadioPackets() {}
}
