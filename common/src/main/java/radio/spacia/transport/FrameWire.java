package radio.spacia.transport;

import radio.spacia.media.OpusFrame;

import java.nio.ByteBuffer;
import java.util.UUID;

/** Application metadata carried as a moq-lite audio track payload. */
final class FrameWire {
    static final int MAX_SIZE = 40 + 1275;
    private static final int MAGIC = 0x53524131;

    static byte[] encode(OpusFrame frame) {
        byte[] data = frame.data();
        return ByteBuffer.allocate(40 + data.length).putInt(MAGIC).put((byte) 1)
                .putLong(frame.epoch().getMostSignificantBits()).putLong(frame.epoch().getLeastSignificantBits())
                .putLong(frame.sequence()).putLong(frame.sampleTime()).put((byte) frame.channels())
                .putShort((short) data.length).put(data).array();
    }

    static OpusFrame decode(byte[] wire) {
        if (wire.length < 41 || wire.length > MAX_SIZE) throw new IllegalArgumentException("Invalid audio frame size");
        ByteBuffer buffer = ByteBuffer.wrap(wire);
        if (buffer.getInt() != MAGIC || buffer.get() != 1) throw new IllegalArgumentException("Invalid audio frame version");
        UUID epoch = new UUID(buffer.getLong(), buffer.getLong());
        long sequence = buffer.getLong();
        long sampleTime = buffer.getLong();
        int channels = buffer.get() & 255;
        int length = buffer.getShort() & 65535;
        if (length != buffer.remaining()) throw new IllegalArgumentException("Invalid audio payload length");
        byte[] data = new byte[length];
        buffer.get(data);
        return new OpusFrame(epoch, sequence, sampleTime, channels, data);
    }

    private FrameWire() {}
}
