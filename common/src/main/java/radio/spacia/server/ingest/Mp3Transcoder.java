package radio.spacia.server.ingest;

import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.util.UUID;
import java.util.function.Consumer;
import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.SampleBuffer;
import radio.spacia.codecs.OpusCodec;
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
        OpusCodec.Encoder encoder = null;
        long inputIndex = -1, outputIndex = 0, sequence = 0;
        int rate = 0, channels = 0, fill = 0;
        short[] frame = null, previous = null;
        UUID epoch = UUID.randomUUID();
        try {
            for (var header = bitstream.readFrame(); header != null; header = bitstream.readFrame()) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("Transcoding cancelled");
                var samples = (SampleBuffer)decoder.decodeFrame(header, bitstream);
                if (encoder == null) {
                    channels = samples.getChannelCount(); rate = samples.getSampleFrequency();
                    if (rate < 8000 || rate > 48000) throw new IOException("Unsupported MP3 sample rate");
                    encoder = new OpusCodec.Encoder(channels, 96000);
                    frame = new short[960 * channels]; previous = new short[channels];
                } else if (channels != samples.getChannelCount() || rate != samples.getSampleFrequency()) {
                    throw new IOException("MP3 format changed during playback");
                }
                short[] pcm = samples.getBuffer();
                for (int offset = 0; offset < samples.getBufferLength(); offset += channels) {
                    inputIndex++;
                    if (inputIndex == 0) System.arraycopy(pcm, offset, previous, 0, channels);
                    while (outputIndex * rate <= inputIndex * 48000L) {
                        double fraction = inputIndex == 0 ? 1 : (outputIndex * rate - (inputIndex - 1) * 48000L) / 48000.0;
                        for (int c = 0; c < channels; c++) frame[fill++] = (short)Math.round(previous[c] + (pcm[offset + c] - previous[c]) * fraction);
                        outputIndex++;
                        if (fill == frame.length) {
                            output.accept(new OpusFrame(epoch, sequence, sequence * 960, channels, encoder.encode(frame)));
                            sequence++; fill = 0;
                        }
                    }
                    System.arraycopy(pcm, offset, previous, 0, channels);
                }
                bitstream.closeFrame();
            }
            if (encoder == null) throw new IOException("No MP3 audio frames found");
            // Discard at most 19.98 ms at end of a finite source; live cancellation never pads silence.
        } catch (javazoom.jl.decoder.JavaLayerException e) {
            throw new IOException("Invalid or interrupted MP3 stream");
        } finally {
            if (encoder != null) encoder.close();
            try { bitstream.close(); } catch (javazoom.jl.decoder.BitstreamException ignored) { }
        }
    }
    private Mp3Transcoder() {}
}
