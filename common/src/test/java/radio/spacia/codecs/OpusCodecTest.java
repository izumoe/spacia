package radio.spacia.codecs;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OpusCodecTest {
    @Test void roundTripsTwentyMillisecondStereoFramesAndReleasesResources() {
        short[] pcm = new short[1920];
        for (int i = 0; i < 960; i++) pcm[i * 2] = pcm[i * 2 + 1] = (short)(Math.sin(i * 2 * Math.PI * 440 / 48000) * 10000);
        try (var encoder = new OpusCodec.Encoder(2, 96000); var decoder = new OpusCodec.Decoder(2)) {
            short[] decoded = decoder.decode(encoder.encode(pcm));
            assertEquals(1920, decoded.length);
            long energy = 0;
            for (short value : decoded) energy += (long)value * value;
            assertTrue(energy > 1000000);
        }
    }
    @Test void rejectsWrongFrameLengthsAndUseAfterClose() {
        var encoder = new OpusCodec.Encoder(1, 64000);
        assertThrows(IllegalArgumentException.class, () -> encoder.encode(new short[959]));
        encoder.close(); encoder.close();
        assertThrows(IllegalStateException.class, () -> encoder.encode(new short[960]));
        assertThrows(IllegalArgumentException.class, () -> new OpusCodec.Encoder(3, 96000));
    }
}
