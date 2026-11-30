package radio.spacia.codecs;

import io.github.jaredmdobson.concentus.OpusApplication;
import io.github.jaredmdobson.concentus.OpusEncoder;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import radio.spacia.media.OpusFrame;
import radio.spacia.transport.MoqAudioClient;
import radio.spacia.transport.MoqAudioServer;
import radio.spacia.transport.CapabilityRegistry;
import static org.junit.jupiter.api.Assertions.*;

class ConcentusCodecTest {
    static Stream<Arguments> codecs() {
        return Stream.of(Arguments.of(false, false, 1), Arguments.of(false, false, 2),
                Arguments.of(true, false, 1), Arguments.of(true, false, 2),
                Arguments.of(false, true, 1), Arguments.of(false, true, 2),
                Arguments.of(true, true, 1), Arguments.of(true, true, 2));
    }

    @ParameterizedTest(name = "java encoder={0}, java decoder={1}, channels={2}") @MethodSource("codecs")
    void interoperatesWithLibopusAndPreservesPitchChannelsAndFrameDuration(boolean javaEncode, boolean javaDecode, int channels) {
        short[] decoded = new short[60 * 960 * channels];
        try (var managedEncoder = javaEncode ? new ConcentusCodec.Encoder(channels, 96000) : null;
             var nativeEncoder = javaEncode ? null : new OpusCodec.Encoder(channels, 96000);
             var managedDecoder = javaDecode ? new ConcentusCodec.Decoder(channels) : null;
             var nativeDecoder = javaDecode ? null : new OpusCodec.Decoder(channels)) {
            for (int frame = 0; frame < 60; frame++) {
                short[] input = tone(frame, channels);
                byte[] packet = javaEncode ? managedEncoder.encode(input) : nativeEncoder.encode(input);
                assertTrue(packet.length > 0 && packet.length <= 1275, "Opus packet left its wire budget");
                short[] pcm = javaDecode ? managedDecoder.decode(packet) : nativeDecoder.decode(packet);
                assertEquals(960 * channels, pcm.length, "Each packet must decode exactly 20 ms");
                System.arraycopy(pcm, 0, decoded, frame * 960 * channels, pcm.length);
            }
        }
        verifyTones(decoded, channels);
    }

    @Test
    void enablesMusicAnalysisAndAcceptsOnlySupportedComplexities() throws Exception {
        for (int complexity : new int[]{-1, 11}) {
            assertThrows(IllegalArgumentException.class, () -> new ConcentusCodec.Encoder(2, 96000, complexity));
        }
        for (int complexity : new int[]{0, 10}) {
            try (var encoder = new ConcentusCodec.Encoder(2, 96000, complexity)) {
                // This pins benchmark metadata, not an unproven claim about perceptual quality.
                var field = ConcentusCodec.Encoder.class.getDeclaredField("encoder");
                field.setAccessible(true);
                var configured = (OpusEncoder)field.get(encoder);
                assertTrue(configured.getEnableAnalysis(), "Benchmark candidate must request analysis");
                assertEquals(complexity, configured.getComplexity());
                assertTrue(encoder.encode(tone(0, 2)).length > 0);
            }
        }
    }

    @Test
    void rejectsInvalidConfigurationFramesAndUseAfterClose() {
        for (int channels : new int[]{Integer.MIN_VALUE, 0, 3, Integer.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> new ConcentusCodec.Encoder(channels, 96000));
            assertThrows(IllegalArgumentException.class, () -> new ConcentusCodec.Decoder(channels));
        }
        for (int bitrate : new int[]{5999, 128001, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> new ConcentusCodec.Encoder(1, bitrate));
        }
        for (int bitrate : new int[]{6000, 128000}) {
            try (var encoder = new ConcentusCodec.Encoder(1, bitrate)) {
                assertTrue(encoder.encode(tone(0, 1)).length > 0);
            }
        }
        var encoder = new ConcentusCodec.Encoder(2, 96000);
        assertThrows(NullPointerException.class, () -> encoder.encode(null));
        for (int size : new int[]{0, 959, 960, 1919, 1921}) {
            assertThrows(IllegalArgumentException.class, () -> encoder.encode(new short[size]));
        }
        byte[] valid = encoder.encode(tone(0, 2));
        encoder.close(); encoder.close();
        assertThrows(IllegalStateException.class, () -> encoder.encode(tone(1, 2)));
        var decoder = new ConcentusCodec.Decoder(2);
        assertEquals(1920, decoder.decode(valid).length);
        decoder.close(); decoder.close();
        assertThrows(IllegalStateException.class, () -> decoder.decode(valid));
    }

    @Test
    void rejectsMalformedOversizedAndNonTwentyMillisecondPackets() throws Exception {
        try (var decoder = new ConcentusCodec.Decoder(2)) {
            assertThrows(NullPointerException.class, () -> decoder.decode(null));
            for (byte[] malformed : new byte[][]{new byte[0], new byte[1276], {(byte)255}, {(byte)255, 0}}) {
                assertThrows(IllegalArgumentException.class, () -> decoder.decode(malformed));
            }
            var raw = new OpusEncoder(48000, 2, OpusApplication.OPUS_APPLICATION_AUDIO);
            for (int samples : new int[]{480, 1920, 2880}) {
                byte[] packet = new byte[1275];
                int length = raw.encode(new short[samples * 2], 0, samples, packet, 0, packet.length);
                byte[] framed = java.util.Arrays.copyOf(packet, length);
                assertThrows(IllegalArgumentException.class, () -> decoder.decode(framed), "Wrong packet duration accepted: " + samples);
            }
        }
    }

    @Test
    void sendsConcentusPacketsThroughRealMoqAndDecodesWithLibopus() throws Exception {
        UUID lease = UUID.randomUUID(), station = UUID.randomUUID(), epoch = UUID.randomUUID();
        var grants = new CapabilityRegistry(1);
        var received = new LinkedBlockingQueue<OpusFrame>();
        short[] decoded = new short[60 * 1920];
        try (var server = new MoqAudioServer(new InetSocketAddress("127.0.0.1", 0), grants,
                     (requestedLease, requestedStation) -> requestedLease.equals(lease) && requestedStation.equals(station), 1);
             var client = MoqAudioClient.connect(server.address(), server.fingerprint(),
                     grants.issue(lease, Instant.now().plusSeconds(60)), station, received::offer);
             var encoder = new ConcentusCodec.Encoder(2, 96000);
             var decoder = new OpusCodec.Decoder(2)) {
            for (int frame = 0; frame < 60; frame++) {
                server.publish(station, new OpusFrame(epoch, frame, frame * 960L, 2, encoder.encode(tone(frame, 2))));
                var delivered = received.poll(5, TimeUnit.SECONDS);
                assertNotNull(delivered, "Real moq dropped the single pending packet");
                assertEquals(frame, delivered.sequence()); assertEquals(frame * 960L, delivered.sampleTime());
                assertEquals(epoch, delivered.epoch()); assertEquals(2, delivered.channels());
                short[] pcm = decoder.decode(delivered.data());
                System.arraycopy(pcm, 0, decoded, frame * 1920, pcm.length);
            }
        }
        verifyTones(decoded, 2);
    }

    static short[] tone(int frame, int channels) {
        short[] input = new short[960 * channels];
        for (int i = 0; i < 960; i++) {
            long sample = frame * 960L + i;
            input[i * channels] = (short)Math.round(9000 * Math.sin(2 * Math.PI * (channels == 1 ? 660 : 440) * sample / 48000));
            if (channels == 2) input[i * channels + 1] = (short)Math.round(11000 * Math.sin(2 * Math.PI * 880 * sample / 48000));
        }
        return input;
    }

    private static void verifyTones(short[] pcm, int channels) {
        for (int channel = 0; channel < channels; channel++) {
            int frequency = channels == 1 ? 660 : channel == 0 ? 440 : 880;
            int crossings = 0, previous = 0, count = 0;
            double ownReal = 0, ownImaginary = 0, otherReal = 0, otherImaginary = 0, energy = 0;
            for (int sample = 10 * 960; sample < 55 * 960; sample++) {
                int value = pcm[sample * channels + channel];
                if (previous <= 0 && value > 0) crossings++;
                previous = value; count++; energy += (double)value * value;
                double own = 2 * Math.PI * frequency * sample / 48000;
                double other = 2 * Math.PI * (frequency == 440 ? 880 : 440) * sample / 48000;
                ownReal += value * Math.cos(own); ownImaginary += value * Math.sin(own);
                otherReal += value * Math.cos(other); otherImaginary += value * Math.sin(other);
            }
            assertEquals(frequency, crossings * 48000.0 / count, 4, "Decoded pitch changed");
            double amplitude = 2 * Math.hypot(ownReal, ownImaginary) / count;
            double crossTalk = 2 * Math.hypot(otherReal, otherImaginary) / count;
            assertTrue(Math.sqrt(energy / count) > 3000, "Decoded audio lost its level");
            assertTrue(amplitude > 6000 && amplitude < 13000, "Decoded tone amplitude changed: " + amplitude);
            assertTrue(amplitude > 10 * crossTalk, "Stereo channels leaked into each other");
        }
    }
}
