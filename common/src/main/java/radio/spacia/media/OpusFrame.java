package radio.spacia.media;

import java.util.Objects;
import java.util.UUID;

/** One 20 ms Opus packet; media time counts sample frames at 48 kHz. */
public record OpusFrame(UUID epoch, long sequence, long sampleTime, int channels, byte[] data) {
    public static final int SAMPLE_RATE = 48_000;
    public static final int SAMPLES_PER_FRAME = 960;

    public OpusFrame {
        Objects.requireNonNull(epoch, "epoch");
        Objects.requireNonNull(data, "data");
        if (sequence < 0 || sampleTime < 0 || (channels != 1 && channels != 2)
                || data.length == 0 || data.length > 1275) {
            throw new IllegalArgumentException("Invalid Opus frame");
        }
        data = data.clone();
    }

    @Override
    public byte[] data() {
        return data.clone();
    }
}
