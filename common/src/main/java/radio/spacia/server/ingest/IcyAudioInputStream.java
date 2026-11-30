package radio.spacia.server.ingest;

import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Removes bounded ICY metadata blocks from the audio byte stream. */
final class IcyAudioInputStream extends FilterInputStream {
    private final int interval;
    private int remaining;
    IcyAudioInputStream(InputStream input, int interval) {
        super(input);
        if (interval < 1 || interval > 16 * 1024 * 1024) throw new IllegalArgumentException("Invalid ICY interval");
        this.interval = remaining = interval;
    }
    private void metadata() throws IOException {
        if (remaining != 0) return;
        int length = in.read();
        if (length < 0) throw new EOFException("Truncated ICY metadata length");
        int bytes = length * 16;
        while (bytes > 0) {
            long skipped = in.skip(bytes);
            if (skipped == 0) { if (in.read() < 0) throw new EOFException("Truncated ICY metadata"); skipped = 1; }
            bytes -= (int)skipped;
        }
        remaining = interval;
    }
    @Override public int read() throws IOException { metadata(); int b = in.read(); if (b >= 0) remaining--; return b; }
    @Override public int read(byte[] b, int off, int len) throws IOException {
        if (len == 0) return 0;
        metadata(); int read = in.read(b, off, Math.min(remaining, len)); if (read > 0) remaining -= read; return read;
    }
    @Override public long skip(long length) throws IOException {
        long skipped = 0;
        while (skipped < length) {
            metadata();
            long count = in.skip(Math.min(length - skipped, remaining));
            if (count == 0) { if (in.read() < 0) break; count = 1; }
            remaining -= (int)count; skipped += count;
        }
        return skipped;
    }
}
