package radio.spacia.integration;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import radio.spacia.client.audio.PcmBuffer;
import radio.spacia.codecs.OpusCodec;
import radio.spacia.media.OpusFrame;
import static org.junit.jupiter.api.Assertions.*;

class FramePcmDecoderTest {
    @Test
    void sharedStationOutputReceivesMediaPositionsAndPublicationResets() {
        var times = new java.util.ArrayList<Long>();
        var samples = new java.util.ArrayList<short[]>();
        var resets = new java.util.concurrent.atomic.AtomicInteger();
        try (var encoder = new OpusCodec.Encoder(2, 96000);
             var decoder = new FramePcmDecoder((decoded, sampleTime) -> { times.add(sampleTime); samples.add(decoded); }, resets::incrementAndGet)) {
            byte[] data = encoder.encode(new short[1920]);
            UUID first = UUID.randomUUID(), next = UUID.randomUUID();
            assertTrue(decoder.accept(new OpusFrame(first, 5, 4800, 2, data)));
            assertFalse(decoder.accept(new OpusFrame(first, 5, 4800, 2, data)));
            assertTrue(decoder.accept(new OpusFrame(first, 8, 7680, 2, data)));
            assertTrue(decoder.accept(new OpusFrame(next, 0, 0, 2, data)));
            assertFalse(decoder.accept(new OpusFrame(first, 9, 8640, 2, data)));
            assertEquals(java.util.List.of(4800L, 7680L, 0L), times);
            assertEquals(2, resets.get());
            assertTrue(samples.stream().allMatch(pcm -> pcm.length == 960));
        }
    }

    @Test
    void decodesOnceDownmixesAndIgnoresDuplicates() {
        var buffer = new PcmBuffer(48000);
        try (var encoder = new OpusCodec.Encoder(2, 96000); var decoder = new FramePcmDecoder(buffer)) {
            short[] pcm = new short[1920];
            for (int i = 0; i < 960; i++) pcm[2 * i] = pcm[2 * i + 1] = (short)(8000 * Math.sin(2 * Math.PI * 440 * i / 48000));
            var frame = new OpusFrame(UUID.randomUUID(), 0, 0, 2, encoder.encode(pcm));
            assertTrue(decoder.accept(frame));
            assertFalse(decoder.accept(frame));
            assertEquals(960, buffer.queuedSamples());
            var output = ByteBuffer.allocate(1920).order(ByteOrder.nativeOrder());
            buffer.read(output); output.flip();
            long energy = 0;
            while (output.hasRemaining()) energy += Math.abs(output.getShort());
            assertTrue(energy > 100_000);
        }
    }

    @Test
    void epochChangeDropsOldPcmAndLateEpochFrames() {
        var buffer = new PcmBuffer(48000);
        try (var encoder = new OpusCodec.Encoder(1, 96000); var decoder = new FramePcmDecoder(buffer)) {
            byte[] data = encoder.encode(new short[960]);
            UUID first = UUID.randomUUID(), second = UUID.randomUUID();
            assertTrue(decoder.accept(new OpusFrame(first, 5, 4800, 1, data)));
            assertTrue(decoder.accept(new OpusFrame(second, 0, 0, 1, data)));
            assertFalse(decoder.accept(new OpusFrame(first, 6, 5760, 1, data)));
            assertEquals(960, buffer.queuedSamples());
            decoder.close(); decoder.close();
            assertThrows(IllegalStateException.class, () -> decoder.accept(new OpusFrame(second, 1, 960, 1, data)));
        }
    }
}
