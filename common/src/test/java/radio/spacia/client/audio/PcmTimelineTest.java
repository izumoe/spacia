package radio.spacia.client.audio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import radio.spacia.radio.SpeakerChannel;
import static org.junit.jupiter.api.Assertions.*;

class PcmTimelineTest {
    @Test
    void stereoReadersShareTheSameFrameClockWithoutDownmixingTheirChannels() {
        var clock = new AtomicLong();
        try (var timeline = new PcmTimeline(8, clock::get)) {
            timeline.offer(new short[]{100, -100, 200, -200, 300, -300, 400, -400}, 100, 2);
            assertEquals(4, timeline.bufferedSamples());
            assertTrue(timeline.start(4));
            try (var left = timeline.openReader(SpeakerChannel.LEFT);
                 var right = timeline.openReader(SpeakerChannel.RIGHT);
                 var mono = timeline.openReader(SpeakerChannel.MONO)) {
                assertArrayEquals(new short[]{100, 200}, read(left, 2));
                assertArrayEquals(new short[]{-100, -200}, read(right, 2));
                assertArrayEquals(new short[]{0, 0}, read(mono, 2));
                clock.set(1_000_000_000L / 48000 + 1);
                try (var joiningRight = timeline.openReader(SpeakerChannel.RIGHT)) {
                    assertEquals(-200, read(joiningRight, 1)[0]);
                }
                assertArrayEquals(new short[]{300, 400}, read(left, 2));
                assertArrayEquals(new short[]{-300, -400}, read(right, 2));
                assertFalse(timeline.isClosed());
            }
        }
    }

    @Test
    void monoSourcesRemainAudibleAtFullLevelOnEitherStereoSpeaker() {
        try (var timeline = new PcmTimeline(8, () -> 0)) {
            timeline.offer(new short[]{32767, -32768, 17, -9}, 0, 1);
            assertTrue(timeline.start(4));
            for (var channel : SpeakerChannel.values()) try (var reader = timeline.openReader(channel)) {
                assertArrayEquals(new short[]{32767, -32768, 17, -9}, read(reader, 4));
            }
        }
    }

    @Test
    void stereoOverflowGapsAndEpochsUseFramesRatherThanInterleavedSampleCounts() {
        try (var timeline = new PcmTimeline(4, () -> 0)) {
            timeline.offer(new short[]{1, 11, 2, 12, 3, 13, 4, 14, 5, 15, 6, 16}, 0, 2);
            assertEquals(4, timeline.bufferedSamples());
            assertTrue(timeline.start(4));
            try (var left = timeline.openReader(SpeakerChannel.LEFT); var right = timeline.openReader(SpeakerChannel.RIGHT)) {
                assertArrayEquals(new short[]{3, 4, 5, 6}, read(left, 4));
                assertArrayEquals(new short[]{13, 14, 15, 16}, read(right, 4));
                timeline.offer(new short[]{7, 17}, 9, 2);
                assertTrue(left.isClosed()); assertTrue(right.isClosed());
                assertTrue(timeline.start(4));
                try (var fresh = timeline.openReader(SpeakerChannel.RIGHT)) {
                    assertArrayEquals(new short[]{0, 0, 0, 17}, read(fresh, 4));
                }
                timeline.clear();
                timeline.offer(new short[]{8, 9}, 0, 1);
                assertTrue(timeline.start(2));
                try (var mono = timeline.openReader(SpeakerChannel.RIGHT)) { assertArrayEquals(new short[]{8, 9}, read(mono, 2)); }
            }
        }
    }

    @Test
    void downmixingUsesWideArithmeticAndRejectsInvalidInterleavedFramesOrLayoutChanges() {
        try (var timeline = new PcmTimeline(8, () -> 0)) {
            assertThrows(IllegalArgumentException.class, () -> timeline.offer(new short[]{1}, 0, 2));
            assertThrows(IllegalArgumentException.class, () -> timeline.offer(new short[]{1}, 0, 0));
            assertThrows(IllegalArgumentException.class, () -> timeline.offer(new short[]{1, 2, 3}, 0, 3));
            timeline.offer(new short[]{32767, 32767, -32768, -32768, 32767, -32768}, 0, 2);
            assertTrue(timeline.start(3));
            try (var mono = timeline.openReader(SpeakerChannel.MONO)) {
                assertArrayEquals(new short[]{32767, -32768, 0}, read(mono, 3));
            }
            assertThrows(IllegalArgumentException.class, () -> timeline.offer(new short[]{1}, 3, 1));
            assertThrows(IllegalArgumentException.class, () -> timeline.offer(new short[]{1, 2}, Long.MAX_VALUE, 2));
        }
    }

    @Test
    void lateReadersJoinTheAudibleClockInsteadOfAnotherReadersPrefetchPosition() {
        var clock = new AtomicLong();
        try (var timeline = new PcmTimeline(72000, clock::get)) {
            short[] samples = ramp(48000);
            timeline.offer(samples, 1_000_000, 1);
            assertTrue(timeline.start(24000));
            try (var early = timeline.openReader(SpeakerChannel.MONO)) {
                var prefetched = read(early, 19200);
                assertEquals(samples[24000], prefetched[0]);
                clock.set(200_000_000);
                try (var late = timeline.openReader(SpeakerChannel.MONO)) {
                    assertArrayEquals(java.util.Arrays.copyOfRange(prefetched, 9600, 10560), read(late, 960));
                    early.close();
                    assertFalse(late.isClosed());
                    assertEquals(samples[34560], read(late, 1)[0]);
                }
            }
        }
    }

    @Test
    void theFirstActualReadAnchorsPlaybackEvenIfTheSoundExecutorStartsLate() {
        var clock = new AtomicLong();
        try (var timeline = new PcmTimeline(72000, clock::get)) {
            timeline.offer(ramp(48000), 0, 1);
            assertTrue(timeline.start(24000));
            clock.set(5_000_000_000L);
            try (var reader = timeline.openReader(SpeakerChannel.MONO)) { assertEquals(24000, read(reader, 1)[0]); }
        }
    }

    @Test
    void missingMediaSamplesBecomeSilenceWithoutShiftingLaterAudio() {
        try (var timeline = new PcmTimeline(16, () -> 0)) {
            timeline.offer(new short[]{1, 2, 3, 4}, 100, 1);
            timeline.offer(new short[]{9, 10, 11, 12}, 108, 1);
            assertTrue(timeline.start(12));
            try (var reader = timeline.openReader(SpeakerChannel.MONO)) {
                assertArrayEquals(new short[]{1, 2, 3, 4, 0, 0, 0, 0, 9, 10, 11, 12, 0, 0}, read(reader, 14));
                assertTrue(reader.isClosed(), "Queued underrun silence must trigger a coherent station restart");
                assertFalse(timeline.start(4));
                timeline.offer(new short[]{13, 14, 15, 16}, 112, 1);
                assertTrue(timeline.start(4));
                try (var fresh = timeline.openReader(SpeakerChannel.MONO)) { assertArrayEquals(new short[]{13, 14, 15, 16}, read(fresh, 4)); }
            }
        }
    }

    @Test
    void overflowAndHugeGapsRetainOnlyTheBoundedLiveWindow() {
        try (var timeline = new PcmTimeline(8, () -> 0)) {
            timeline.offer(ramp(20), 0, 1);
            assertEquals(8, timeline.bufferedSamples());
            assertTrue(timeline.start(8));
            try (var reader = timeline.openReader(SpeakerChannel.MONO)) { assertArrayEquals(new short[]{12, 13, 14, 15, 16, 17, 18, 19}, read(reader, 8)); }
            timeline.offer(new short[]{42}, Long.MAX_VALUE / 2, 1);
            assertEquals(8, timeline.bufferedSamples());
            assertTrue(timeline.start(8));
            try (var reader = timeline.openReader(SpeakerChannel.MONO)) { assertArrayEquals(new short[]{0, 0, 0, 0, 0, 0, 0, 42}, read(reader, 8)); }
        }
    }

    @Test
    void anEpochResetInvalidatesEveryOldReaderAndRebuffersTheNewPublication() {
        try (var timeline = new PcmTimeline(16, () -> 0)) {
            timeline.offer(new short[]{1, 2, 3, 4}, 500, 1);
            assertTrue(timeline.start(4));
            try (var old = timeline.openReader(SpeakerChannel.MONO)) {
                long generation = timeline.generation();
                timeline.clear();
                assertTrue(old.isClosed());
                assertTrue(timeline.generation() > generation);
                assertEquals(0, timeline.bufferedSamples());
                assertFalse(timeline.start(4));
                timeline.offer(new short[]{9, 8, 7, 6}, 0, 1);
                assertTrue(timeline.start(4));
                try (var current = timeline.openReader(SpeakerChannel.MONO)) { assertArrayEquals(new short[]{9, 8, 7, 6}, read(current, 4)); }
                timeline.close();
                assertThrows(IllegalStateException.class, () -> timeline.openReader(SpeakerChannel.MONO));
            }
        }
    }

    @Test
    void overwritingTheAudiblePositionInvalidatesAllReadersTogether() {
        try (var timeline = new PcmTimeline(16, () -> 0)) {
            timeline.offer(ramp(16), 0, 1);
            assertTrue(timeline.start(8));
            try (var first = timeline.openReader(SpeakerChannel.MONO); var second = timeline.openReader(SpeakerChannel.MONO)) {
                read(first, 4); read(second, 4);
                timeline.offer(java.util.Arrays.copyOfRange(ramp(32), 16, 32), 16, 1);
                assertTrue(first.isClosed()); assertTrue(second.isClosed());
                assertTrue(timeline.start(8));
                try (var restarted = timeline.openReader(SpeakerChannel.MONO)) { assertEquals(24, read(restarted, 1)[0]); }
            }
        }
    }

    @Test
    void pausingFreezesTheSharedClockAndResumingPreservesPhase() {
        var clock = new AtomicLong();
        try (var timeline = new PcmTimeline(72000, clock::get)) {
            timeline.offer(ramp(48000), 0, 1); timeline.start(24000);
            try (var first = timeline.openReader(SpeakerChannel.MONO); var second = timeline.openReader(SpeakerChannel.MONO)) {
                assertArrayEquals(read(first, 960), read(second, 960));
                clock.set(20_000_000); timeline.setPaused(true);
                clock.set(5_020_000_000L);
                try (var paused = timeline.openReader(SpeakerChannel.MONO)) { assertEquals(24960, read(paused, 1)[0]); }
                timeline.setPaused(false); clock.addAndGet(20_000_000);
                try (var resumed = timeline.openReader(SpeakerChannel.MONO)) { assertEquals(25920, read(resumed, 1)[0]); }
                timeline.clear();
                assertTrue(first.isClosed()); assertTrue(second.isClosed());
                assertFalse(timeline.start(24000));
                timeline.offer(ramp(48000), 0, 1); assertTrue(timeline.start(24000));
                try (var fresh = timeline.openReader(SpeakerChannel.MONO); var linked = timeline.openReader(SpeakerChannel.MONO)) {
                    assertArrayEquals(read(fresh, 960), read(linked, 960));
                }
            }
        }
    }

    @Test
    void rejectsInvalidSizingTimestampsAndReaderUseBeforePrebuffering() {
        assertThrows(IllegalArgumentException.class, () -> new PcmTimeline(0));
        try (var timeline = new PcmTimeline(8, () -> 0)) {
            assertThrows(IllegalArgumentException.class, () -> timeline.start(9));
            assertThrows(IllegalArgumentException.class, () -> timeline.start(0));
            assertFalse(timeline.start(1));
            assertThrows(IllegalStateException.class, () -> timeline.openReader(SpeakerChannel.MONO));
            assertThrows(IllegalArgumentException.class, () -> timeline.offer(new short[]{1}, -1, 1));
            timeline.offer(new short[]{1, 2}, 10, 1);
            assertThrows(IllegalArgumentException.class, () -> timeline.offer(new short[]{3}, 9, 1));
            timeline.start(2);
            try (var reader = timeline.openReader(SpeakerChannel.MONO)) { assertThrows(IllegalArgumentException.class, () -> reader.read(ByteBuffer.allocate(3))); }
        }
    }

    private static short[] ramp(int count) {
        short[] samples = new short[count];
        for (int i = 0; i < count; i++) samples[i] = (short)(i % 30000);
        return samples;
    }

    private static short[] read(PcmInput input, int samples) {
        var output = ByteBuffer.allocate(samples * 2).order(ByteOrder.nativeOrder());
        input.read(output); output.flip();
        short[] values = new short[samples];
        for (int i = 0; i < samples; i++) values[i] = output.getShort();
        return values;
    }
}
