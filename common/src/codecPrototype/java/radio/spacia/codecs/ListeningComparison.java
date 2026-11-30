package radio.spacia.codecs;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;
import org.lwjgl.system.MemoryStack;
import static org.lwjgl.util.opus.Opus.*;

/** Matched listening files with declared codec delay removed and source levels preserved. */
public final class ListeningComparison {
    private static final AudioFormat FORMAT = new AudioFormat(48000, 16, 2, true, false);

    public static void main(String[] args) throws Exception {
        if (args.length < 2) throw new IllegalArgumentException("Expected output directory and one or more 48 kHz stereo PCM WAVs");
        Path directory = Path.of(args[0]);
        Files.createDirectories(directory);
        var metrics = new StringBuilder("clip,encoder,decoder,samples_per_channel,encoder_delay_samples,peak,clipped_samples,rms_dbfs,waveform_snr_db\n");
        for (int file = 1; file < args.length; file++) {
            Path input = Path.of(args[file]);
            String name = input.getFileName().toString().replaceFirst("\\.[^.]+$", "");
            if (!name.matches("[A-Za-z0-9_-]+")) throw new IllegalArgumentException("Use a simple input filename: " + input);
            short[] reference = read(input);
            if (reference.length == 0) throw new IllegalArgumentException("Input audio is empty: " + input);
            write(directory.resolve(name + "-reference.wav"), reference);
            append(metrics, name, "reference", "reference", reference, reference, 0);
            short[] nativePcm = null, managedPcm = null;
            for (boolean managedEncoder : new boolean[]{false, true}) {
                for (boolean managedDecoder : new boolean[]{false, true}) {
                    var decoded = roundTrip(reference, managedEncoder, managedDecoder);
                    String encoder = managedEncoder ? "concentus" : "native";
                    String decoder = managedDecoder ? "concentus" : "native";
                    write(directory.resolve(name + "-" + encoder + "-" + decoder + ".wav"), decoded.pcm());
                    append(metrics, name, encoder, decoder, reference, decoded.pcm(), decoded.delaySamples());
                    if (!managedEncoder && !managedDecoder) nativePcm = decoded.pcm();
                    if (managedEncoder && managedDecoder) managedPcm = decoded.pcm();
                }
            }
            writePair(directory.resolve(name + "-native-then-concentus.wav"), nativePcm, managedPcm);
        }
        Files.writeString(directory.resolve("metrics.csv"), metrics);
        System.out.print(metrics);
        System.out.println("Listening files: " + directory.toAbsolutePath());
    }

    static short[] read(Path path) throws IOException {
        try (var stream = AudioSystem.getAudioInputStream(path.toFile())) {
            var format = stream.getFormat();
            if (!format.matches(FORMAT)) throw new IOException("Expected 48 kHz signed 16-bit little-endian stereo PCM: " + format);
            byte[] data = stream.readAllBytes();
            if (data.length % 4 != 0) throw new IOException("Incomplete stereo PCM frame");
            short[] samples = new short[data.length / 2];
            ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples);
            return samples;
        } catch (UnsupportedAudioFileException failure) {
            throw new IOException("Unsupported WAV input", failure);
        }
    }

    static void write(Path path, short[] samples) throws IOException {
        if (samples.length % 2 != 0) throw new IllegalArgumentException("Incomplete stereo PCM frame");
        byte[] data = new byte[samples.length * 2];
        ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples);
        try (var stream = new AudioInputStream(new ByteArrayInputStream(data), FORMAT, samples.length / 2)) {
            AudioSystem.write(stream, AudioFileFormat.Type.WAVE, path.toFile());
        }
    }

    static void writePair(Path path, short[] nativePcm, short[] managedPcm) throws IOException {
        if (nativePcm.length == 0 || nativePcm.length % 2 != 0 || nativePcm.length != managedPcm.length) {
            throw new IllegalArgumentException("Expected equal nonempty stereo clips");
        }
        short[] pair = new short[nativePcm.length + 96000 + managedPcm.length];
        System.arraycopy(nativePcm, 0, pair, 0, nativePcm.length);
        System.arraycopy(managedPcm, 0, pair, nativePcm.length + 96000, managedPcm.length);
        write(path, pair);
    }

    record RoundTrip(short[] pcm, int delaySamples) {}

    static RoundTrip roundTrip(short[] input, boolean managedEncoder, boolean managedDecoder) throws Exception {
        if (input.length == 0 || input.length % 2 != 0) throw new IllegalArgumentException("Expected nonempty stereo PCM");
        try (var javaEncoder = managedEncoder ? new OpusCodec.Encoder(2, 96000) : null;
             var nativeEncoder = managedEncoder ? null : new NativeOpusCodec.Encoder(2, 96000);
             var javaDecoder = managedDecoder ? new OpusCodec.Decoder(2) : null;
             var nativeDecoder = managedDecoder ? null : new NativeOpusCodec.Decoder(2)) {
            int delay = managedEncoder ? managedLookahead(javaEncoder) : nativeLookahead(nativeEncoder);
            int packets = (input.length / 2 + delay + 959) / 960;
            short[] decoded = new short[packets * 1920];
            short[] frame = new short[1920];
            for (int packet = 0; packet < packets; packet++) {
                Arrays.fill(frame, (short)0);
                int offset = packet * frame.length;
                if (offset < input.length) System.arraycopy(input, offset, frame, 0, Math.min(frame.length, input.length - offset));
                byte[] opus = managedEncoder ? javaEncoder.encode(frame) : nativeEncoder.encode(frame);
                short[] pcm = managedDecoder ? javaDecoder.decode(opus) : nativeDecoder.decode(opus);
                if (pcm.length != frame.length) throw new IllegalStateException("Codec did not produce 20 ms stereo PCM");
                System.arraycopy(pcm, 0, decoded, offset, pcm.length);
            }
            return new RoundTrip(Arrays.copyOfRange(decoded, delay * 2, delay * 2 + input.length), delay);
        }
    }

    private static int managedLookahead(OpusCodec.Encoder encoder) throws ReflectiveOperationException {
        // Query the codec without adding a listening-only method to the production API.
        var field = OpusCodec.Encoder.class.getDeclaredField("encoder");
        field.setAccessible(true);
        return ((io.github.jaredmdobson.concentus.OpusEncoder)field.get(encoder)).getLookahead();
    }

    private static int nativeLookahead(NativeOpusCodec.Encoder encoder) throws ReflectiveOperationException {
        var field = NativeOpusCodec.Encoder.class.getDeclaredField("handle");
        field.setAccessible(true);
        long handle = field.getLong(encoder);
        try (var stack = MemoryStack.stackPush()) {
            var delay = stack.mallocInt(1);
            if (opus_encoder_ctl(handle, OPUS_SET_COMPLEXITY(10)) < 0
                    || opus_encoder_ctl(handle, OPUS_SET_VBR(1)) < 0
                    || opus_encoder_ctl(handle, OPUS_SET_VBR_CONSTRAINT(1)) < 0
                    || opus_encoder_ctl(handle, OPUS_GET_LOOKAHEAD(delay)) < 0) {
                throw new IllegalStateException("Cannot configure native comparison encoder");
            }
            return delay.get(0);
        }
    }

    record Levels(int peak, int clippedSamples, double rmsDbfs) {}

    static Levels levels(short[] samples) {
        if (samples.length == 0) throw new IllegalArgumentException("Expected nonempty PCM");
        int peak = 0, clipped = 0;
        double energy = 0;
        for (short sample : samples) {
            peak = Math.max(peak, Math.abs((int)sample));
            if (sample == Short.MIN_VALUE || sample == Short.MAX_VALUE) clipped++;
            energy += (double)sample * sample;
        }
        return new Levels(peak, clipped, 10 * Math.log10(energy / samples.length / (32768.0 * 32768)));
    }

    private static void append(StringBuilder csv, String name, String encoder, String decoder,
            short[] reference, short[] pcm, int delay) {
        var level = levels(pcm);
        double signal = 0, noise = 0;
        for (int i = 0; i < pcm.length; i++) {
            signal += (double)reference[i] * reference[i];
            double difference = reference[i] - pcm[i];
            noise += difference * difference;
        }
        double snr = noise == 0 ? Double.POSITIVE_INFINITY : 10 * Math.log10(signal / noise);
        csv.append(String.format(Locale.ROOT, "%s,%s,%s,%d,%d,%d,%d,%.6f,%.6f%n", name, encoder, decoder,
                pcm.length / 2, delay, level.peak(), level.clippedSamples(), level.rmsDbfs(), snr));
    }

    private ListeningComparison() {}
}
