package radio.spacia.server.ingest;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Consumer;
import com.sedmelluq.discord.lavaplayer.natives.aac.AacDecoder;
import radio.spacia.media.OpusFrame;

/** Detects direct MP3 or AAC/ADTS audio without trusting URL suffixes or HTTP content types. */
public final class AudioTranscoder {
    private static final int[] AAC_SAMPLE_RATES = {96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000};
    private static final MethodHandle AAC_STREAM_INFO = aacStreamInfoQuery();
    public static void transcode(InputStream input, Consumer<OpusFrame> output) throws IOException {
        var checked = new PushbackInputStream(input, 10);
        byte[] prefix = checked.readNBytes(10);
        if (prefix.length == 10 && prefix[0] == 'I' && prefix[1] == 'D' && prefix[2] == '3') {
            int size = 0;
            for (int i = 6; i < 10; i++) {
                if ((prefix[i] & 0x80) != 0) throw new IOException("Invalid ID3 metadata size");
                size = size << 7 | prefix[i];
            }
            if (size > 65536) throw new IOException("ID3 metadata exceeds 64 KiB");
            checked.skipNBytes(size);
            if (prefix[3] == 4 && (prefix[5] & 0x10) != 0) checked.skipNBytes(10);
            prefix = checked.readNBytes(10);
        }
        checked.unread(prefix);
        if (prefix.length >= 2 && (prefix[0] & 255) == 255 && (prefix[1] & 0xf6) == 0xf0) {
            transcodeAdts(checked, output);
        } else if (prefix.length >= 2 && (prefix[0] & 255) == 255 && (prefix[1] & 0xe6) == 0xe2) {
            Mp3Transcoder.transcode(checked, output);
        } else throw new IOException("Expected a direct MP3 or AAC/ADTS audio stream");
    }

    private static void transcodeAdts(InputStream input, Consumer<OpusFrame> output) throws IOException {
        byte[] header = new byte[7];
        byte[] payload = new byte[8192];
        var encoded = ByteBuffer.allocateDirect(8192);
        var decoded = ByteBuffer.allocateDirect(8192).order(ByteOrder.nativeOrder()).asShortBuffer();
        short[] pcm = new short[4096];
        AacDecoder decoder = null;
        AacDecoder.StreamInfo info = null;
        PcmOpusEncoder encoder = null;
        int configuration = -1;
        try {
            while (true) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("Transcoding cancelled");
                int first = input.read();
                if (first < 0) break;
                header[0] = (byte)first;
                if (input.readNBytes(header, 1, 6) != 6) throw new EOFException("Truncated AAC header");
                if (first != 255 || (header[1] & 0xf6) != 0xf0) throw new IOException("Invalid AAC/ADTS header");
                int profile = (header[2] & 255) >>> 6;
                int frequency = (header[2] >>> 2) & 15;
                int channels = (header[2] & 1) << 2 | (header[3] & 255) >>> 6;
                if (profile != 1) throw new IOException("AAC requires LC or HE-AAC in ADTS");
                if (frequency < 3 || frequency > 11) throw new IOException("AAC sample rate must be 8 to 48 kHz");
                if (channels < 1 || channels > 2) throw new IOException("AAC requires mono or stereo channels");
                if ((header[6] & 3) != 0) throw new IOException("Multiple AAC raw blocks per ADTS frame are unsupported");
                int current = frequency << 3 | channels;
                if (configuration != -1 && configuration != current) throw new IOException("AAC format changed during playback");
                int headerSize = (header[1] & 1) != 0 ? 7 : 9;
                int length = (header[3] & 3) << 11 | (header[4] & 255) << 3 | (header[5] & 255) >>> 5;
                if (length <= headerSize) throw new IOException("Invalid AAC frame length");
                if (headerSize == 9) input.skipNBytes(2);
                length -= headerSize;
                if (input.readNBytes(payload, 0, length) != length) throw new EOFException("Truncated AAC frame");
                if (decoder == null) {
                    configuration = current;
                    decoder = new AacDecoder();
                    if (decoder.configure(AacDecoder.AAC_LC, AAC_SAMPLE_RATES[frequency], channels) != 0)
                        throw new IOException("Unsupported AAC decoder configuration");
                }
                encoded.clear(); encoded.put(payload, 0, length).flip();
                if (decoder.fill(encoded) != length) throw new IOException("AAC decoder input buffer is full");
                boolean probing = info == null;
                if (probing) {
                    info = decoder.resolveStreamInfo();
                    if (info == null) throw new IOException("Incomplete AAC audio frame");
                    if (info.channels < 1 || info.channels > 2 || info.frameSize < 1 || info.frameSize > 2048)
                        throw new IOException("Unsupported decoded AAC format");
                    encoder = new PcmOpusEncoder(info.sampleRate, info.channels, output);
                }
                int drained = 0;
                for (; decoder.decode(decoded, false); drained++) {
                    if (drained == 4) throw new IOException("AAC decoder exceeded its frame budget");
                    long format = (long)info.sampleRate << 32 | (long)info.frameSize << 16 | info.channels;
                    if (aacStreamInfo(decoder) != format) throw new IOException("Decoded AAC format changed during playback");
                    int count = info.frameSize * info.channels;
                    decoded.clear(); decoded.get(pcm, 0, count);
                    encoder.accept(pcm, count, info.sampleRate, info.channels);
                }
                // The initial stream-info probe consumes one frame without returning PCM.
                if (drained == 0 && !probing) throw new IOException("Complete AAC frame produced no decoded audio");
            }
            if (encoder == null) throw new IOException("No AAC audio frames found");
        } catch (RuntimeException error) {
            throw new IOException("Invalid AAC audio frame", error);
        } finally {
            if (encoder != null) encoder.close();
            if (decoder != null) decoder.close();
        }
    }

    private static long aacStreamInfo(AacDecoder decoder) throws IOException {
        try { return (long)AAC_STREAM_INFO.invokeExact(decoder); }
        catch (IOException error) { throw error; }
        catch (RuntimeException | Error error) { throw error; }
        catch (Throwable error) { throw new IOException("Cannot inspect decoded AAC format", error); }
    }

    private static MethodHandle aacStreamInfoQuery() {
        // Lavaplayer 2.2.7's public probe consumes audio; its native query reads the actual SBR/PS format without decoding.
        try {
            var lookup = MethodHandles.lookup();
            var decoder = MethodHandles.privateLookupIn(AacDecoder.class, lookup);
            var libraryType = Class.forName("com.sedmelluq.discord.lavaplayer.natives.aac.AacDecoderLibrary");
            var library = MethodHandles.privateLookupIn(libraryType, lookup);
            var query = library.findVirtual(libraryType, "getStreamInfo", MethodType.methodType(long.class, long.class));
            query = MethodHandles.filterArguments(query, 0, decoder.findGetter(AacDecoder.class, "library", libraryType),
                    decoder.findGetter(AacDecoder.class, "instance", long.class));
            return MethodHandles.permuteArguments(query, MethodType.methodType(long.class, AacDecoder.class), 0, 0);
        } catch (ReflectiveOperationException | RuntimeException error) {
            var failure = MethodHandles.throwException(long.class, IOException.class)
                    .bindTo(new IOException("AAC requires Lavaplayer 2.2.7's native stream-info API", error));
            return MethodHandles.dropArguments(failure, 0, AacDecoder.class);
        }
    }

    private AudioTranscoder() {}
}
