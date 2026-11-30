package radio.spacia.integration;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import radio.spacia.client.audio.PcmBuffer;
import radio.spacia.client.audio.PcmTimeline;
import radio.spacia.client.audio.PcmInput;
import radio.spacia.codecs.OpusCodec;
import radio.spacia.media.OpusFrame;
import radio.spacia.radio.SpeakerChannel;
import static org.junit.jupiter.api.Assertions.*;

class FramePcmDecoderTest {
    @Test
    void sharedStationOutputReceivesMediaPositionsAndPublicationResets() {
        try (var timeline = new PcmTimeline(9600); var encoder = new OpusCodec.Encoder(2, 96000);
             var decoder = new FramePcmDecoder(timeline)) {
            byte[] data = encoder.encode(new short[1920]);
            UUID first = UUID.randomUUID(), next = UUID.randomUUID();
            assertTrue(decoder.accept(new OpusFrame(first, 5, 4800, 2, data)));
            assertEquals(960, timeline.bufferedSamples());
            assertFalse(decoder.accept(new OpusFrame(first, 5, 4800, 2, data)));
            assertEquals(960, timeline.bufferedSamples());
            assertTrue(decoder.accept(new OpusFrame(first, 8, 7680, 2, data)));
            assertEquals(3840, timeline.bufferedSamples(), "missing media frames retain their timestamp positions");
            assertTrue(timeline.start(3840));
            try (var old = timeline.openReader(SpeakerChannel.RIGHT)) {
                long generation = timeline.generation();
                assertTrue(decoder.accept(new OpusFrame(next, 0, 0, 2, data)));
                assertTrue(old.isClosed());
                assertTrue(timeline.generation() > generation);
                assertFalse(decoder.accept(new OpusFrame(first, 9, 8640, 2, data)));
                assertEquals(960, timeline.bufferedSamples());
            }
        }
    }

    @Test
    void realOpusStereoPreservesDifferentTonesForLeftAndRightSpeakers() {
        try (var timeline = new PcmTimeline(48000); var encoder = new OpusCodec.Encoder(2, 96000);
             var decoder = new FramePcmDecoder(timeline)) {
            UUID epoch = UUID.randomUUID();
            short[] pcm = new short[1920];
            for (int frame = 0; frame < 30; frame++) {
                for (int i = 0; i < 960; i++) {
                    int position = frame * 960 + i;
                    pcm[2 * i] = (short)(10000 * Math.sin(2 * Math.PI * 440 * position / 48000));
                    pcm[2 * i + 1] = (short)(10000 * Math.sin(2 * Math.PI * 880 * position / 48000));
                }
                assertTrue(decoder.accept(new OpusFrame(epoch, frame, frame * 960L, 2, encoder.encode(pcm))));
            }
            assertEquals(28800, timeline.bufferedSamples());
            assertTrue(timeline.start(19200));
            timeline.setPaused(true);
            try (var left = timeline.openReader(SpeakerChannel.LEFT); var right = timeline.openReader(SpeakerChannel.RIGHT);
                 var mono = timeline.openReader(SpeakerChannel.MONO)) {
                short[] leftSamples = read(left), rightSamples = read(right), mixed = read(mono);
                assertEquals(440, frequency(leftSamples), 10);
                assertEquals(880, frequency(rightSamples), 10);
                for (int i = 0; i < mixed.length; i++) assertEquals((short)((leftSamples[i] + rightSamples[i]) / 2), mixed[i]);
            }
        }
    }

    @Test
    void realOpusMonoHasTheSameFullLevelSignalForEverySpeakerRole() {
        try (var timeline = new PcmTimeline(48000); var encoder = new OpusCodec.Encoder(1, 96000);
             var decoder = new FramePcmDecoder(timeline)) {
            UUID epoch = UUID.randomUUID();
            short[] pcm = new short[960];
            for (int frame = 0; frame < 30; frame++) {
                for (int i = 0; i < pcm.length; i++) pcm[i] = (short)(10000 * Math.sin(2 * Math.PI * 440 * (frame * 960 + i) / 48000));
                assertTrue(decoder.accept(new OpusFrame(epoch, frame, frame * 960L, 1, encoder.encode(pcm))));
            }
            assertTrue(timeline.start(19200));
            timeline.setPaused(true);
            try (var mono = timeline.openReader(SpeakerChannel.MONO)) {
                short[] expected = read(mono);
                assertEquals(440, frequency(expected), 10);
                for (var channel : new SpeakerChannel[]{SpeakerChannel.LEFT, SpeakerChannel.RIGHT}) {
                    try (var reader = timeline.openReader(channel)) { assertArrayEquals(expected, read(reader)); }
                }
            }
        }
    }

    private static short[] read(PcmInput input) {
        var output = ByteBuffer.allocate(9600 * 2).order(ByteOrder.nativeOrder());
        input.read(output); output.flip();
        short[] samples = new short[9600];
        output.asShortBuffer().get(samples);
        return samples;
    }

    private static double frequency(short[] samples) {
        int crossings = 0;
        long energy = 0;
        short previous = 0;
        for (short sample : samples) {
            if (previous <= 0 && sample > 0) crossings++;
            previous = sample; energy += (long)sample * sample;
        }
        assertTrue(energy / samples.length > 1_000_000, "selected channel must contain real decoded audio");
        return crossings * 48000.0 / samples.length;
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
