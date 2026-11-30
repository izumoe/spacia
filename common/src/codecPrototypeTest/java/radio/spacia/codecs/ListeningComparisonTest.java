package radio.spacia.codecs;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.stream.Stream;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import static org.junit.jupiter.api.Assertions.*;

class ListeningComparisonTest {
    @TempDir Path directory;

    @Test
    void preservesEveryStereoPcmSampleInTheReferenceWav() throws Exception {
        short[] samples = {Short.MIN_VALUE, Short.MAX_VALUE, -12345, 12345, -1, 0};
        Path file = directory.resolve("reference.wav");
        ListeningComparison.write(file, samples);
        assertArrayEquals(samples, ListeningComparison.read(file));
        assertThrows(IllegalArgumentException.class, () -> ListeningComparison.write(file, new short[3]));
    }

    @Test
    void rejectsFilesThatWouldMakeTheComparisonChangeFormat() throws Exception {
        Path file = directory.resolve("wrong.wav");
        for (var format : new AudioFormat[]{new AudioFormat(44100, 16, 2, true, false),
                new AudioFormat(48000, 16, 1, true, false), new AudioFormat(48000, 24, 2, true, false)}) {
            try (var audio = new AudioInputStream(new ByteArrayInputStream(new byte[format.getFrameSize() * 100]), format, 100)) {
                AudioSystem.write(audio, AudioFileFormat.Type.WAVE, file.toFile());
            }
            assertThrows(IOException.class, () -> ListeningComparison.read(file));
        }
        Files.write(file, new byte[]{1, 2, 3});
        assertThrows(IOException.class, () -> ListeningComparison.read(file));
    }

    static Stream<Arguments> codecs() {
        return Stream.of(Arguments.of(false, false), Arguments.of(true, false),
                Arguments.of(false, true), Arguments.of(true, true));
    }

    @ParameterizedTest @MethodSource("codecs")
    void trimsDeclaredCodecDelayAndFlushesTheLastPartialFrame(boolean managedEncoder, boolean managedDecoder) throws Exception {
        short[] input = new short[30103 * 2];
        var random = new Random(714);
        for (int i = 0; i < input.length; i++) input[i] = (short)(random.nextInt(10001) - 5000);
        var result = ListeningComparison.roundTrip(input, managedEncoder, managedDecoder);
        assertEquals(input.length, result.pcm().length, "Padding and decoder delay must not alter the comparison duration");
        assertTrue(result.delaySamples() > 0 && result.delaySamples() < 960);
        for (int channel = 0; channel < 2; channel++) {
            int bestLag = -9;
            double bestCorrelation = Double.NEGATIVE_INFINITY;
            for (int lag = -8; lag <= 8; lag++) {
                double correlation = 0;
                for (int sample = 1000; sample < 29000; sample++) {
                    correlation += (double)input[sample * 2 + channel] * result.pcm()[(sample + lag) * 2 + channel];
                }
                if (correlation > bestCorrelation) { bestCorrelation = correlation; bestLag = lag; }
            }
            assertEquals(0, bestLag, "Declared encoder lookahead must yield sample-aligned files");
        }
        Path file = directory.resolve("decoded.wav");
        ListeningComparison.write(file, result.pcm());
        assertArrayEquals(result.pcm(), ListeningComparison.read(file));
    }

    @Test
    void reportsLevelsAndClippingWithoutNormalizingTheAudio() {
        var levels = ListeningComparison.levels(new short[]{Short.MIN_VALUE, Short.MAX_VALUE, 0, 0});
        assertEquals(32768, levels.peak());
        assertEquals(2, levels.clippedSamples());
        assertTrue(Double.isFinite(levels.rmsDbfs()));
        assertEquals(Double.NEGATIVE_INFINITY, ListeningComparison.levels(new short[4]).rmsDbfs());
        assertThrows(IllegalArgumentException.class, () -> ListeningComparison.levels(new short[0]));
        assertThrows(IllegalArgumentException.class, () -> ListeningComparison.roundTrip(new short[0], true, true));
        assertThrows(IllegalArgumentException.class, () -> ListeningComparison.roundTrip(new short[3], true, true));
    }

    @Test
    void writesNativeThenOneSecondOfSilenceThenConcentusWithoutChangingSamples() throws Exception {
        short[] nativePcm = {-12000, 12000, -1, 1, 0, 32700};
        short[] managedPcm = {-11000, 11000, -2, 2, 0, 32600};
        Path file = directory.resolve("pair.wav");
        ListeningComparison.writePair(file, nativePcm, managedPcm);
        short[] pair = ListeningComparison.read(file);
        assertEquals(nativePcm.length + 96000 + managedPcm.length, pair.length);
        assertArrayEquals(nativePcm, java.util.Arrays.copyOfRange(pair, 0, nativePcm.length));
        assertArrayEquals(new short[96000], java.util.Arrays.copyOfRange(pair, nativePcm.length, nativePcm.length + 96000));
        assertArrayEquals(managedPcm, java.util.Arrays.copyOfRange(pair, nativePcm.length + 96000, pair.length));
        assertThrows(IllegalArgumentException.class, () -> ListeningComparison.writePair(file, new short[0], new short[0]));
        assertThrows(IllegalArgumentException.class, () -> ListeningComparison.writePair(file, new short[3], new short[3]));
        assertThrows(IllegalArgumentException.class, () -> ListeningComparison.writePair(file, new short[4], new short[6]));
    }
}
