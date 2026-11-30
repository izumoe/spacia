package radio.spacia.server.ingest;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IcyAudioInputStreamTest {
    @Test void allReadModesPreserveAudioAndPublishTrackChanges() throws Exception {
        byte[] audio = "abcdefghijklmnopq".getBytes(StandardCharsets.US_ASCII);
        byte[] body = interleave(audio, 4, "StreamTitle='first';", "StreamTitle='second';");
        for (int mode = 0; mode < 3; mode++) {
            var titles = new ArrayList<String>();
            try (var stream = new IcyAudioInputStream(new ByteArrayInputStream(body), 4, titles::add)) {
                var actual = new ByteArrayOutputStream();
                if (mode == 0) {
                    for (int value; (value = stream.read()) != -1;) actual.write(value);
                } else if (mode == 1) {
                    byte[] buffer = new byte[11];
                    for (int count; (count = stream.read(buffer, 2, 7)) != -1;) actual.write(buffer, 2, count);
                } else {
                    stream.skipNBytes(6);
                    actual.write(audio, 0, 6);
                    actual.write(stream.readAllBytes());
                }
                assertArrayEquals(audio, actual.toByteArray());
                assertEquals(List.of("first", "second"), titles);
            }
        }
    }

    @Test void partialMetadataReadsAndUnavailableSkipPreserveBoundaries() throws Exception {
        byte[] audio = "abcdefghijklmnopq".getBytes(StandardCharsets.US_ASCII);
        var input = new FilterInputStream(new ByteArrayInputStream(interleave(audio, 4, "StreamTitle='track';"))) {
            @Override public int read(byte[] bytes, int offset, int length) throws IOException {
                return in.read(bytes, offset, Math.min(1, length));
            }
            @Override public long skip(long length) { return 0; }
        };
        var titles = new ArrayList<String>();
        try (var stream = new IcyAudioInputStream(input, 4, titles::add)) {
            assertEquals(9, stream.skip(9));
            assertArrayEquals("jklmnopq".getBytes(StandardCharsets.US_ASCII), stream.readAllBytes());
            assertEquals(List.of("track"), titles);
        }
    }

    @Test void zeroLengthOperationsDoNotConsumeMetadata() throws Exception {
        var titles = new ArrayList<String>();
        try (var stream = stream("StreamTitle='track';", StandardCharsets.UTF_8, titles)) {
            assertEquals('a', stream.read());
            assertEquals(0, stream.read(new byte[0], 0, 0));
            assertEquals(0, stream.skip(0));
            assertEquals(0, stream.skip(-1));
            assertTrue(titles.isEmpty());
            assertEquals('b', stream.read());
            assertEquals(List.of("track"), titles);
        }
    }

    @Test void unchangedOrMissingMetadataRetainsTitleAndExplicitEmptyClears() throws Exception {
        var titles = new ArrayList<String>();
        byte[] body = interleave("abcdefghi".getBytes(StandardCharsets.US_ASCII), 1,
                "StreamTitle='track';", "", "StreamUrl='https://example.org';", "StreamTitle='track';",
                "StreamTitle='';", "StreamTitle='';", "StreamTitle='other';", "StreamTitle='other';");
        try (var stream = new IcyAudioInputStream(new ByteArrayInputStream(body), 1, titles::add)) {
            assertEquals("abcdefghi", new String(stream.readAllBytes(), StandardCharsets.US_ASCII));
            assertEquals(List.of("track", "", "other"), titles);
        }
    }

    @Test void decodesUtf8AndLegacyLatin1() throws Exception {
        for (Charset charset : List.of(StandardCharsets.UTF_8, StandardCharsets.ISO_8859_1)) {
            var titles = new ArrayList<String>();
            try (var stream = stream("StreamTitle='Björk - Jóga';", charset, titles)) { stream.readAllBytes(); }
            assertEquals(List.of("Björk - Jóga"), titles);
        }
        var titles = new ArrayList<String>();
        try (var stream = stream("StreamTitle='東京 🎵';", StandardCharsets.UTF_8, titles)) { stream.readAllBytes(); }
        assertEquals(List.of("東京 🎵"), titles);
    }

    @Test void extractsOnlyCompleteTitleFieldsAndKeepsApostrophes() throws Exception {
        var titles = new ArrayList<String>();
        byte[] body = interleave("abcde".getBytes(StandardCharsets.US_ASCII), 1,
                "StreamUrl='StreamTitle=\"wrong\"';StreamTitle='Guns N' Roses - Don't Cry';",
                "OtherStreamTitle='wrong';", "StreamTitle='unterminated", "StreamTitle=not-quoted;");
        try (var stream = new IcyAudioInputStream(new ByteArrayInputStream(body), 1, titles::add)) { stream.readAllBytes(); }
        assertEquals(List.of("Guns N' Roses - Don't Cry"), titles);
    }

    @Test void emitsPlainSingleLineTitlesAndDeduplicatesSanitizedValues() throws Exception {
        var titles = new ArrayList<String>();
        byte[] body = interleave("abc".getBytes(StandardCharsets.US_ASCII), 1,
                "StreamTitle='  §aArtist§r\r\n\t -   Song\u0001\u202e ';", "StreamTitle='Artist - Song';");
        try (var stream = new IcyAudioInputStream(new ByteArrayInputStream(body), 1, titles::add)) { stream.readAllBytes(); }
        assertEquals(List.of("Artist - Song"), titles);
    }

    @Test void limitsTitleWithoutSplittingSupplementaryCharacters() throws Exception {
        var titles = new ArrayList<String>();
        byte[] body = interleave("abcd".getBytes(StandardCharsets.US_ASCII), 1,
                "StreamTitle='" + "a".repeat(255) + "🎵rest';",
                "StreamTitle='" + "a".repeat(254) + "🎵rest';", "StreamTitle='" + "x".repeat(4050) + "';");
        try (var stream = new IcyAudioInputStream(new ByteArrayInputStream(body), 1, titles::add)) { stream.readAllBytes(); }
        assertEquals(List.of("a".repeat(255), "a".repeat(254) + "🎵", "x".repeat(256)), titles);
    }

    @Test void truncatedLengthOrBlockFailsWithoutPublishingPartialTitle() throws Exception {
        for (byte[] body : List.of(new byte[]{'a'}, new byte[]{'a', 1}, new byte[]{'a', 1, 'S'})) {
            var titles = new ArrayList<String>();
            try (var stream = new IcyAudioInputStream(new ByteArrayInputStream(body), 1, titles::add)) {
                assertEquals('a', stream.read());
                assertThrows(EOFException.class, stream::read);
                assertTrue(titles.isEmpty());
            }
        }
    }

    @Test void validatesIntervalAndReadBoundsBeforeReading() throws Exception {
        for (int interval : new int[]{0, -1, 16 * 1024 * 1024 + 1})
            assertThrows(IllegalArgumentException.class, () -> new IcyAudioInputStream(new ByteArrayInputStream(new byte[0]), interval, title -> {}));
        try (var stream = stream("StreamTitle='track';", StandardCharsets.UTF_8, new ArrayList<>())) {
            assertThrows(NullPointerException.class, () -> stream.read(null, 0, 0));
            assertThrows(IndexOutOfBoundsException.class, () -> stream.read(new byte[1], -1, 0));
            assertThrows(IndexOutOfBoundsException.class, () -> stream.read(new byte[1], 0, 2));
            assertEquals('a', stream.read());
        }
    }

    private static IcyAudioInputStream stream(String metadata, Charset charset, List<String> titles) throws IOException {
        var body = new ByteArrayOutputStream();
        body.write('a'); writeMetadata(body, metadata.getBytes(charset)); body.write('b'); body.write(0);
        return new IcyAudioInputStream(new ByteArrayInputStream(body.toByteArray()), 1, titles::add);
    }

    static byte[] interleave(byte[] audio, int interval, String... metadata) throws IOException {
        var body = new ByteArrayOutputStream();
        for (int offset = 0, block = 0; offset < audio.length; offset += interval, block++) {
            int count = Math.min(interval, audio.length - offset);
            body.write(audio, offset, count);
            if (count == interval) writeMetadata(body, (block < metadata.length ? metadata[block] : "").getBytes(StandardCharsets.UTF_8));
        }
        return body.toByteArray();
    }

    private static void writeMetadata(ByteArrayOutputStream body, byte[] metadata) throws IOException {
        int blocks = (metadata.length + 15) / 16;
        if (blocks > 255) throw new IllegalArgumentException("Test metadata is too long");
        body.write(blocks); body.write(metadata); body.write(new byte[blocks * 16 - metadata.length]);
    }
}
