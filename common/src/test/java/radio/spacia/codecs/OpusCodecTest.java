package radio.spacia.codecs;

import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusEncoder;
import java.util.Arrays;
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

    @Test void validatesMonoStereoAndBitrateBoundaries() {
        for (int channels : new int[]{Integer.MIN_VALUE, 0, 3, Integer.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> new OpusCodec.Encoder(channels, 96000));
            assertThrows(IllegalArgumentException.class, () -> new OpusCodec.Decoder(channels));
        }
        for (int bitrate : new int[]{Integer.MIN_VALUE, 5999, 128001, Integer.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> new OpusCodec.Encoder(1, bitrate));
        }
        for (int channels : new int[]{1, 2}) for (int bitrate : new int[]{6000, 128000}) {
            try (var encoder = new OpusCodec.Encoder(channels, bitrate);
                 var decoder = new OpusCodec.Decoder(channels)) {
                byte[] packet = encoder.encode(new short[960 * channels]);
                assertTrue(packet.length > 0 && packet.length <= 1275);
                assertEquals(960 * channels, decoder.decode(packet).length);
            }
        }
    }

    @Test void rejectsMalformedPacketsAndValidPacketsWithOtherDurations() throws Exception {
        try (var decoder = new OpusCodec.Decoder(2)) {
            assertThrows(NullPointerException.class, () -> decoder.decode(null));
            for (byte[] packet : new byte[][]{new byte[0], new byte[1276], {(byte)255}, {(byte)255, 0},
                    {(byte)0xfb, (byte)0xc1}, {(byte)0xf1, 0}}) {
                assertThrows(IllegalArgumentException.class, () -> decoder.decode(packet));
            }
            var encoder = new OpusEncoder(48000, 2, OpusApplication.OPUS_APPLICATION_AUDIO);
            for (int samples : new int[]{480, 1920, 2880}) {
                byte[] packet = new byte[1275];
                int length = encoder.encode(new short[samples * 2], 0, samples, packet, 0, packet.length);
                byte[] wrongDuration = Arrays.copyOf(packet, length);
                assertThrows(IllegalArgumentException.class, () -> decoder.decode(wrongDuration));
            }
        }
    }

    @Test void ownsReturnedPacketsAndPcmAndClosesBothCodecDirections() {
        var encoder = new OpusCodec.Encoder(2, 96000);
        var decoder = new OpusCodec.Decoder(2);
        try {
            assertThrows(NullPointerException.class, () -> encoder.encode(null));
            for (int length : new int[]{0, 959, 960, 1919, 1921}) {
                assertThrows(IllegalArgumentException.class, () -> encoder.encode(new short[length]));
            }
            short[] input = new short[1920];
            for (int i = 0; i < 960; i++) input[2 * i] = input[2 * i + 1] = (short)(9000 * Math.sin(2 * Math.PI * 440 * i / 48000));
            byte[] first = encoder.encode(input), savedPacket = first.clone();
            short[] pcm = decoder.decode(first), savedPcm = pcm.clone();
            for (int i = 0; i < 5; i++) decoder.decode(encoder.encode(new short[1920]));
            assertArrayEquals(savedPacket, first, "Later encodes must not overwrite published packets");
            assertArrayEquals(savedPcm, pcm, "Later decodes must not overwrite playback PCM");
        } finally {
            encoder.close(); encoder.close();
            decoder.close(); decoder.close();
        }
        assertThrows(IllegalStateException.class, () -> encoder.encode(new short[1920]));
        assertThrows(IllegalStateException.class, () -> decoder.decode(new byte[]{0}));
    }
}
