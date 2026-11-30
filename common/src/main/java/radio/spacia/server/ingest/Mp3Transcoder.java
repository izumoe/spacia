package radio.spacia.server.ingest;

import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.util.function.Consumer;
import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.SampleBuffer;
import radio.spacia.media.OpusFrame;

/** Blocking MP3 decoding and streaming resampling; run only on a media worker. */
public final class Mp3Transcoder {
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
        }
        checked.unread(prefix);
        var bitstream = new Bitstream(checked);
        var decoder = new Decoder();
        PcmOpusEncoder encoder = null;
        try {
            for (var header = bitstream.readFrame(); header != null; header = bitstream.readFrame()) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("Transcoding cancelled");
                var samples = (SampleBuffer)decoder.decodeFrame(header, bitstream);
                if (encoder == null) {
                    encoder = new PcmOpusEncoder(samples.getSampleFrequency(), samples.getChannelCount(), output);
                }
                encoder.accept(samples.getBuffer(), samples.getBufferLength(), samples.getSampleFrequency(), samples.getChannelCount());
                bitstream.closeFrame();
            }
            if (encoder == null) throw new IOException("No MP3 audio frames found");
        } catch (javazoom.jl.decoder.JavaLayerException e) {
            throw new IOException("Invalid or interrupted MP3 stream");
        } finally {
            if (encoder != null) encoder.close();
            try { bitstream.close(); } catch (javazoom.jl.decoder.BitstreamException ignored) { }
        }
    }
    private Mp3Transcoder() {}
}
