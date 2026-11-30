package radio.spacia.server.ingest;

import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Consumer;

/** Removes bounded ICY metadata blocks and publishes plain track titles. */
final class IcyAudioInputStream extends FilterInputStream {
    private final int interval;
    private final Consumer<String> titles;
    private final CharsetDecoder utf8 = StandardCharsets.UTF_8.newDecoder();
    private byte[] metadata = new byte[255 * 16];
    private byte[] previous = new byte[255 * 16];
    private int previousLength;
    private String title = "";
    private int remaining;
    IcyAudioInputStream(InputStream input, int interval, Consumer<String> titles) {
        super(input);
        if (interval < 1 || interval > 16 * 1024 * 1024) throw new IllegalArgumentException("Invalid ICY interval");
        this.interval = remaining = interval;
        this.titles = Objects.requireNonNull(titles);
    }
    private void metadata() throws IOException {
        if (remaining != 0) return;
        int length = in.read();
        if (length < 0) throw new EOFException("Truncated ICY metadata length");
        int bytes = length * 16;
        int offset = 0;
        while (offset < bytes) {
            int count = in.read(metadata, offset, bytes - offset);
            if (count < 0) throw new EOFException("Truncated ICY metadata");
            if (count == 0) {
                int value = in.read();
                if (value < 0) throw new EOFException("Truncated ICY metadata");
                metadata[offset++] = (byte)value;
            } else offset += count;
        }
        if (bytes > 0 && !Arrays.equals(metadata, 0, bytes, previous, 0, previousLength)) {
            publishTitle(bytes);
            var swap = previous; previous = metadata; metadata = swap;
            previousLength = bytes;
        }
        remaining = interval;
    }
    private void publishTitle(int length) {
        int end = 0;
        while (end < length && metadata[end] != 0) end++;
        for (int field = 0; field < end;) {
            while (field < end && (metadata[field] == ';' || metadata[field] == ' ')) field++;
            int equals = field;
            while (equals < end && metadata[equals] != '=' && metadata[equals] != ';') equals++;
            if (equals + 1 >= end || metadata[equals] != '=' || metadata[equals + 1] != '\'') return;
            int value = equals + 2;
            int close = value;
            while (close + 1 < end && !(metadata[close] == '\'' && metadata[close + 1] == ';')) close++;
            if (close + 1 >= end) return;
            if (equals - field == 11 && matchesTitleKey(field)) {
                String decoded;
                try { decoded = utf8.decode(ByteBuffer.wrap(metadata, value, close - value)).toString(); }
                catch (CharacterCodingException malformedUtf8) {
                    decoded = new String(metadata, value, close - value, StandardCharsets.ISO_8859_1);
                }
                String plain = plainTitle(decoded);
                if (!plain.equals(title)) { title = plain; titles.accept(plain); }
                return;
            }
            field = close + 2;
        }
    }
    private boolean matchesTitleKey(int offset) {
        String key = "StreamTitle";
        for (int i = 0; i < key.length(); i++) if (metadata[offset + i] != key.charAt(i)) return false;
        return true;
    }
    private static String plainTitle(String decoded) {
        var plain = new StringBuilder(Math.min(256, decoded.length()));
        boolean space = false;
        for (int offset = 0; offset < decoded.length();) {
            int codePoint = decoded.codePointAt(offset); offset += Character.charCount(codePoint);
            if (codePoint == '§') {
                if (offset < decoded.length() && "0123456789abcdefklmnorx".indexOf(Character.toLowerCase(decoded.charAt(offset))) >= 0) offset++;
                continue;
            }
            if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
                space = !plain.isEmpty(); continue;
            }
            if (Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT) continue;
            int units = Character.charCount(codePoint);
            if (plain.length() + (space ? 1 : 0) + units > 256) break;
            if (space) { plain.append(' '); space = false; }
            plain.appendCodePoint(codePoint);
        }
        return plain.toString();
    }
    @Override public int read() throws IOException { metadata(); int b = in.read(); if (b >= 0) remaining--; return b; }
    @Override public int read(byte[] b, int off, int len) throws IOException {
        Objects.checkFromIndexSize(off, len, b.length);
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
