package radio.spacia.server.ingest;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import radio.spacia.codecs.OpusCodec;
import radio.spacia.media.OpusFrame;

/** Fixture gate only: this does not certify the ingest parser or malformed-input handling. */
public final class JaadFixtureProbe {
    private record Fixture(String name, int rate, int channels, int left, int right) {}
    private static final Fixture[] FIXTURES = {
            new Fixture("tone-stereo.aac", 44100, 2, 440, 440),
            new Fixture("tone-mono.aac", 32000, 1, 880, 0),
            new Fixture("tone-stereo-22050.aac", 22050, 2, 660, 660),
            new Fixture("tone-he.aac", 44100, 2, 660, 660),
            new Fixture("tone-he-v2.aac", 44100, 2, 330, 330),
            new Fixture("tone-split.aac", 44100, 2, 440, 880)
    };

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected decoder name");
        int failures = 0;
        for (var fixture : FIXTURES) {
            try {
                verify(args[0], fixture);
                System.out.println("PASS " + fixture.name());
            } catch (Exception | AssertionError failure) {
                failures++;
                System.out.println("FAIL " + fixture.name() + ": " + failure);
                failure.printStackTrace(System.out);
            }
        }
        System.out.printf("SUMMARY %s: %d/%d fixture gates passed%n", args[0], FIXTURES.length - failures, FIXTURES.length);
        if (failures != 0) System.exit(1);
    }

    private static void verify(String candidate, Fixture fixture) throws Exception {
        var frames = transcode(candidate, fixture);
        require(frames.size() >= 48 && frames.size() <= 65, "roughly one second including encoder padding");
        int channels = fixture.channels();
        long[] energy = new long[channels];
        int[] crossings = new int[channels], previous = new int[channels];
        int samples = 0;
        try (var decoder = new OpusCodec.Decoder(channels)) {
            for (int i = 0; i < frames.size(); i++) {
                var frame = frames.get(i);
                require(frame.sequence() == i && frame.sampleTime() == i * 960L, "monotonic 20 ms timeline");
                require(frame.epoch().equals(frames.getFirst().epoch()), "stable epoch");
                require(frame.channels() == channels, "decoded channel count");
                short[] pcm = decoder.decode(frame.data());
                require(pcm.length == 960 * channels, "960 samples per channel");
                // Match AudioTranscoderTest's window and thresholds, extended to both channels.
                if (i < 10 || i >= 45) continue;
                for (int j = 0; j < pcm.length; j += channels) {
                    for (int c = 0; c < channels; c++) {
                        int sample = pcm[j + c];
                        if (previous[c] <= 0 && sample > 0) crossings[c]++;
                        previous[c] = sample;
                        energy[c] += (long) sample * sample;
                    }
                    samples++;
                }
            }
        }
        for (int c = 0; c < channels; c++) {
            double pitch = crossings[c] * 48000.0 / samples;
            long power = energy[c] / samples;
            System.out.printf(Locale.ROOT, "METRIC %s channel=%d opusFrames=%d pitch=%.4f energy=%d%n",
                    fixture.name(), c, frames.size(), pitch, power);
            require(power > 100000, "decoded audio must be audible");
            require(Math.abs(pitch - (c == 0 ? fixture.left() : fixture.right())) <= 10,
                    "pitch must remain within 10 Hz: " + pitch);
        }
    }

    private static ArrayList<OpusFrame> transcode(String candidate, Fixture fixture) throws Exception {
        byte[] adts = Files.readAllBytes(Path.of("common/src/test/resources/radio/spacia/ingest", fixture.name()));
        int frequency = adts[2] >>> 2 & 15, coreChannels = (adts[2] & 1) << 2 | (adts[3] & 255) >>> 6;
        byte[] config = {(byte) (2 << 3 | frequency >>> 1), (byte) ((frequency & 1) << 7 | coreChannels << 3)};
        var decoder = new Candidate(candidate, config);
        var frames = new ArrayList<OpusFrame>();
        PcmOpusEncoder encoder = null;
        try {
            for (int offset = 0; offset < adts.length;) {
                // These are checked-in valid fixtures. Production ADTS validation remains untouched.
                int length = (adts[offset + 3] & 3) << 11 | (adts[offset + 4] & 255) << 3 | (adts[offset + 5] & 255) >>> 5;
                int header = (adts[offset + 1] & 1) == 0 ? 9 : 7;
                var pcm = decoder.decode(Arrays.copyOfRange(adts, offset + header, offset + length));
                offset += length;
                require(decoder.rate == fixture.rate(), "decoded sample rate: " + decoder.rate);
                if (encoder == null) encoder = new PcmOpusEncoder(decoder.rate, decoder.channels, frames::add);
                encoder.accept(pcm, pcm.length, decoder.rate, decoder.channels);
            }
        } finally {
            if (encoder != null) encoder.close();
        }
        return frames;
    }

    private static final class Candidate {
        private final String name;
        private final Object decoder, buffer;
        private final Class<?> type;
        private final Method decode;
        private int rate, channels;

        private Candidate(String name, byte[] config) throws Exception {
            this.name = name;
            type = Class.forName("net.sourceforge.jaad.aac.Decoder");
            if (name.equals("jcodec")) {
                decoder = type.getConstructor(ByteBuffer.class).newInstance(ByteBuffer.wrap(config));
                buffer = null;
                decode = type.getMethod("decodeFrame", ByteBuffer.class, ByteBuffer.class);
            } else {
                Class<?> sampleBuffer = Class.forName(name.equals("vavi") ? "net.sourceforge.jaad.SampleBuffer" : "net.sourceforge.jaad.aac.SampleBuffer");
                buffer = sampleBuffer.getConstructor().newInstance();
                decoder = name.equals("vavi") ? type.getMethod("create", byte[].class).invoke(null, (Object) config)
                        : type.getConstructor(byte[].class).newInstance((Object) config);
                decode = type.getMethod("decodeFrame", byte[].class, sampleBuffer);
            }
        }

        private short[] decode(byte[] frame) throws Exception {
            ByteBuffer pcm;
            int reportedChannels;
            try {
                if (name.equals("jcodec")) {
                    pcm = (ByteBuffer) decode.invoke(decoder, ByteBuffer.wrap(frame), ByteBuffer.allocate(16384).order(ByteOrder.LITTLE_ENDIAN));
                    Object metadata = type.getMethod("getMeta").invoke(decoder);
                    rate = integer(metadata, "getSampleRate");
                    reportedChannels = integer(metadata, "getChannels");
                    if (pcm == null) throw new IOException("Decoder returned no PCM");
                    pcm.order(ByteOrder.LITTLE_ENDIAN);
                } else {
                    decode.invoke(decoder, frame, buffer);
                    rate = integer(buffer, "getSampleRate");
                    reportedChannels = integer(buffer, "getChannels");
                    require(integer(buffer, "getBitsPerSample") == 16, "16-bit PCM");
                    pcm = ByteBuffer.wrap((byte[]) buffer.getClass().getMethod("getData").invoke(buffer))
                            .order((boolean) buffer.getClass().getMethod("isBigEndian").invoke(buffer) ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
                }
            } catch (InvocationTargetException failure) {
                throw new IOException("JAAD rejected AAC frame", failure.getCause());
            }
            channels = reportedChannels;
            if (name.equals("dieter")) {
                // This fork always duplicates mono in SampleBuffer. Its public API does not expose actual PS channels.
                var elements = type.getDeclaredField("syntacticElements");
                elements.setAccessible(true);
                Object state = elements.get(decoder);
                var data = state.getClass().getDeclaredField("data");
                data.setAccessible(true);
                channels = ((float[][]) data.get(state)).length;
            }
            require(channels >= 1 && channels <= 2 && rate >= 8000 && rate <= 48000, "supported PCM format");
            require(pcm.remaining() > 0 && pcm.remaining() % (reportedChannels * 2) == 0, "complete PCM frame");
            short[] samples = new short[pcm.remaining() / (reportedChannels * 2) * channels];
            int offset = 0;
            while (pcm.hasRemaining()) {
                for (int c = 0; c < reportedChannels; c++) {
                    short sample = pcm.getShort();
                    if (c < channels) samples[offset++] = sample;
                }
            }
            return samples;
        }

        private static int integer(Object target, String method) throws Exception {
            return (int) target.getClass().getMethod(method).invoke(target);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
