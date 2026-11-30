package radio.spacia.server.ingest;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.stream.Stream;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import radio.spacia.codecs.OpusCodec;
import radio.spacia.media.OpusFrame;
import static org.junit.jupiter.api.Assertions.*;

class AudioTranscoderTest {
    static Stream<Arguments> tones() {
        return Stream.of(Arguments.of("tone.mp3", 2, 440), Arguments.of("tone-stereo.aac", 2, 440),
                Arguments.of("tone-mono.aac", 1, 880), Arguments.of("tone-stereo-22050.aac", 2, 660), Arguments.of("tone-he.aac", 2, 660),
                Arguments.of("tone-he-v2.aac", 2, 330));
    }

    @ParameterizedTest @MethodSource("tones")
    void detectsRealAudioAndPreservesPitchInMonotonicTwentyMillisecondOpus(String resource, int channels, int frequency) throws Exception {
        var frames = transcode(bytes(resource));
        assertTrue(frames.size() >= 48 && frames.size() <= 65, "roughly one second including encoder padding");
        int crossings = 0, sampleCount = 0;
        long energy = 0;
        short previous = 0;
        try (var decoder = new OpusCodec.Decoder(channels)) {
            for (int i = 0; i < frames.size(); i++) {
                var frame = frames.get(i);
                assertEquals(i, frame.sequence()); assertEquals(i * 960L, frame.sampleTime());
                assertEquals(frames.getFirst().epoch(), frame.epoch()); assertEquals(channels, frame.channels());
                short[] pcm = decoder.decode(frame.data());
                assertEquals(960 * channels, pcm.length);
                if (i < 10 || i >= 45) continue;
                for (int j = 0; j < pcm.length; j += channels) {
                    if (previous <= 0 && pcm[j] > 0) crossings++;
                    energy += (long)pcm[j] * pcm[j]; sampleCount++; previous = pcm[j];
                }
            }
        }
        assertTrue(energy / sampleCount > 100000, "decoded audio must be audible");
        assertEquals(frequency, crossings * 48000.0 / sampleCount, 10, "resampling preserves pitch");
    }

    @Test void detectsAacAfterBoundedId3Metadata() throws Exception {
        byte[] audio = bytes("tone-stereo.aac");
        byte[] tagged = new byte[audio.length + 26];
        System.arraycopy(new byte[]{'I', 'D', '3', 4, 0, 0, 0, 0, 0, 16}, 0, tagged, 0, 10);
        System.arraycopy(audio, 0, tagged, 26, audio.length);
        assertEquals(transcode(audio).size(), transcode(tagged).size());
    }

    @Test void rejectsOversizedAndTruncatedId3BeforeDecoding() {
        assertThrows(IOException.class, () -> transcode(new byte[]{'I', 'D', '3', 4, 0, 0, 1, 0, 0, 0}));
        assertThrows(IOException.class, () -> transcode(new byte[]{'I', 'D', '3', 4, 0, 0, 0, 0, 0, 16}));
    }

    @Test void rejectsTruncatedAacHeaderAndPayload() throws Exception {
        byte[] audio = bytes("tone-stereo.aac");
        assertThrows(IOException.class, () -> transcode(Arrays.copyOf(audio, 6)));
        assertThrows(IOException.class, () -> transcode(Arrays.copyOf(audio, 12)));
        byte[] crc = Arrays.copyOf(audio, 8); crc[1] &= 0xfe;
        assertThrows(IOException.class, () -> transcode(crc));
    }

    @Test void rejectsMalformedPayloadWithoutProducingAudio() throws Exception {
        byte[] audio = bytes("tone-stereo.aac");
        int firstFrame = (audio[3] & 3) << 11 | (audio[4] & 255) << 3 | (audio[5] & 255) >>> 5;
        audio = Arrays.copyOf(audio, firstFrame);
        Arrays.fill(audio, 7, audio.length, (byte)255);
        byte[] corrupt = audio;
        assertThrows(IOException.class, () -> AudioTranscoder.transcode(new ByteArrayInputStream(corrupt), frame -> fail("Malformed AAC produced audio")));
    }

    @Test void stopsAtTheFirstCorruptFrameAfterValidAacWithoutUnboundedNativeWarnings() throws Exception {
        byte[] audio = bytes("tone-stereo.aac");
        int length = (audio[3] & 3) << 11 | (audio[4] & 255) << 3 | (audio[5] & 255) >>> 5;
        var input = new java.io.ByteArrayOutputStream();
        input.write(audio, 0, length);
        byte[] corrupt = Arrays.copyOf(audio, length);
        Arrays.fill(corrupt, 7, corrupt.length, (byte)255);
        for (int i = 0; i < 16; i++) input.write(corrupt);
        var warnings = new ArrayList<String>();
        var logger = (org.apache.logging.log4j.core.Logger)LogManager.getLogger("com.sedmelluq.discord.lavaplayer.natives.aac.AacDecoder");
        boolean additive = logger.isAdditive();
        var level = logger.getLevel();
        var capture = new AbstractAppender("aac-corruption", null, null, true, Property.EMPTY_ARRAY) {
            @Override public void append(LogEvent event) { warnings.add(event.getMessage().getFormattedMessage()); }
        };
        capture.start(); logger.addAppender(capture); logger.setAdditive(false); logger.setLevel(org.apache.logging.log4j.Level.WARN);
        try {
            var source = new ByteArrayInputStream(input.toByteArray());
            assertThrows(IOException.class, () -> AudioTranscoder.transcode(source, frame -> fail("Corrupt AAC produced audio")));
            assertTrue(source.available() >= 15 * length, "stop at the first complete corrupt frame");
            assertEquals(1, warnings.size(), "the failed native decode is logged once");
            assertTrue(warnings.getFirst().startsWith("Skipping corrupt AAC frame, decoder returned error"));
        } finally {
            logger.removeAppender(capture); logger.setAdditive(additive); logger.setLevel(level); capture.stop();
        }
    }

    @Test void rejectsUnsupportedProfilesRatesChannelsAndMultipleRawBlocks() throws Exception {
        byte[] audio = bytes("tone-stereo.aac");
        byte[] main = audio.clone(); main[2] &= 0x3f;
        assertThrows(IOException.class, () -> transcode(main));
        byte[] frequency = audio.clone(); frequency[2] = (byte)(frequency[2] & 0xc3 | 15 << 2);
        assertThrows(IOException.class, () -> transcode(frequency));
        byte[] channels = audio.clone(); channels[3] = (byte)(channels[3] & 0x3f | 3 << 6);
        assertThrows(IOException.class, () -> transcode(channels));
        byte[] blocks = audio.clone(); blocks[6] |= 1;
        assertThrows(IOException.class, () -> transcode(blocks));
    }

    @Test void rejectsAacFrameLengthSmallerThanItsHeader() throws Exception {
        byte[] audio = bytes("tone-stereo.aac");
        audio[3] &= 0xfc; audio[4] = 0; audio[5] = (byte)(audio[5] & 0x1f | 6 << 5);
        assertThrows(IOException.class, () -> transcode(audio));
    }

    @Test void rejectsMidstreamAacFormatChanges() throws Exception {
        byte[] audio = bytes("tone-stereo.aac");
        int secondFrame = (audio[3] & 3) << 11 | (audio[4] & 255) << 3 | (audio[5] & 255) >>> 5;
        audio[secondFrame + 2] = (byte)(audio[secondFrame + 2] & 0xc3 | 3 << 2);
        assertThrows(IOException.class, () -> transcode(audio));
    }

    @Test void rejectsImplicitSbrFormatChangesEvenWhenAdtsConfigurationStaysTheSame() throws Exception {
        byte[] lc = bytes("tone-stereo-22050.aac"), he = bytes("tone-he.aac");
        assertEquals(lc[2] & 0xfd, he[2] & 0xfd, "same AAC profile and core sample rate");
        assertEquals(lc[3] & 0xc0, he[3] & 0xc0, "same ADTS channels");
        var input = new java.io.ByteArrayOutputStream();
        input.write(lc); input.write(he);
        assertThrows(IOException.class, () -> transcode(input.toByteArray()));
    }

    @Test void rejectsNonAudioAndPlaylists() {
        assertThrows(IOException.class, () -> transcode(new byte[]{1, 2, 3}));
        assertThrows(IOException.class, () -> transcode("#EXTM3U\nhttps://example.com/radio.aac\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
    }

    @Test void interruptionStopsAacBeforeProducingAudio() throws Exception {
        byte[] audio = bytes("tone-stereo.aac");
        Thread.currentThread().interrupt();
        try { assertThrows(IOException.class, () -> transcode(audio)); }
        finally { Thread.interrupted(); }
    }

    private static ArrayList<OpusFrame> transcode(byte[] audio) throws IOException {
        var frames = new ArrayList<OpusFrame>();
        AudioTranscoder.transcode(new ByteArrayInputStream(audio), frames::add);
        return frames;
    }

    private static byte[] bytes(String name) throws IOException {
        try (var input = AudioTranscoderTest.class.getResourceAsStream("/radio/spacia/ingest/" + name)) {
            return input.readAllBytes();
        }
    }
}
