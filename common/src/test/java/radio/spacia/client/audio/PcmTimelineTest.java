package radio.spacia.client.audio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PcmTimelineTest {
    @Test
    void lateReadersJoinTheAudibleClockInsteadOfAnotherReadersPrefetchPosition() {
        var clock = new AtomicLong();
        try (var timeline = new PcmTimeline(72000, clock::get)) {
            short[] samples = ramp(48000);
            timeline.offer(samples, 1_000_000);
            assertTrue(timeline.start(24000));
            try (var early = timeline.openReader()) {
                var prefetched = read(early, 19200);
                assertEquals(samples[24000], prefetched[0]);
                clock.set(200_000_000);
                try (var late = timeline.openReader()) {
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
            timeline.offer(ramp(48000), 0);
            assertTrue(timeline.start(24000));
            clock.set(5_000_000_000L);
            try (var reader = timeline.openReader()) { assertEquals(24000, read(reader, 1)[0]); }
        }
    }

    @Test
    void missingMediaSamplesBecomeSilenceWithoutShiftingLaterAudio() {
        try (var timeline = new PcmTimeline(16, () -> 0)) {
            timeline.offer(new short[]{1, 2, 3, 4}, 100);
            timeline.offer(new short[]{9, 10, 11, 12}, 108);
            assertTrue(timeline.start(12));
            try (var reader = timeline.openReader()) {
                assertArrayEquals(new short[]{1, 2, 3, 4, 0, 0, 0, 0, 9, 10, 11, 12, 0, 0}, read(reader, 14));
                assertTrue(reader.isClosed(), "Queued underrun silence must trigger a coherent station restart");
                assertFalse(timeline.start(4));
                timeline.offer(new short[]{13, 14, 15, 16}, 112);
                assertTrue(timeline.start(4));
                try (var fresh = timeline.openReader()) { assertArrayEquals(new short[]{13, 14, 15, 16}, read(fresh, 4)); }
            }
        }
    }

    @Test
    void overflowAndHugeGapsRetainOnlyTheBoundedLiveWindow() {
        try (var timeline = new PcmTimeline(8, () -> 0)) {
            timeline.offer(ramp(20), 0);
            assertEquals(8, timeline.bufferedSamples());
            assertTrue(timeline.start(8));
            try (var reader = timeline.openReader()) { assertArrayEquals(new short[]{12, 13, 14, 15, 16, 17, 18, 19}, read(reader, 8)); }
            timeline.offer(new short[]{42}, Long.MAX_VALUE / 2);
            assertEquals(8, timeline.bufferedSamples());
            assertTrue(timeline.start(8));
            try (var reader = timeline.openReader()) { assertArrayEquals(new short[]{0, 0, 0, 0, 0, 0, 0, 42}, read(reader, 8)); }
        }
    }

    @Test
    void anEpochResetInvalidatesEveryOldReaderAndRebuffersTheNewPublication() {
        try (var timeline = new PcmTimeline(16, () -> 0)) {
            timeline.offer(new short[]{1, 2, 3, 4}, 500);
            assertTrue(timeline.start(4));
            try (var old = timeline.openReader()) {
                long generation = timeline.generation();
                timeline.clear();
                assertTrue(old.isClosed());
                assertTrue(timeline.generation() > generation);
                assertEquals(0, timeline.bufferedSamples());
                assertFalse(timeline.start(4));
                timeline.offer(new short[]{9, 8, 7, 6}, 0);
                assertTrue(timeline.start(4));
                try (var current = timeline.openReader()) { assertArrayEquals(new short[]{9, 8, 7, 6}, read(current, 4)); }
                timeline.close();
                assertThrows(IllegalStateException.class, timeline::openReader);
            }
        }
    }

    @Test
    void overwritingTheAudiblePositionInvalidatesAllReadersTogether() {
        try (var timeline = new PcmTimeline(16, () -> 0)) {
            timeline.offer(ramp(16), 0);
            assertTrue(timeline.start(8));
            try (var first = timeline.openReader(); var second = timeline.openReader()) {
                read(first, 4); read(second, 4);
                timeline.offer(java.util.Arrays.copyOfRange(ramp(32), 16, 32), 16);
                assertTrue(first.isClosed()); assertTrue(second.isClosed());
                assertTrue(timeline.start(8));
                try (var restarted = timeline.openReader()) { assertEquals(24, read(restarted, 1)[0]); }
            }
        }
    }

    @Test
    void pausingFreezesTheSharedClockAndResumingPreservesPhase() {
        var clock = new AtomicLong();
        try (var timeline = new PcmTimeline(72000, clock::get)) {
            timeline.offer(ramp(48000), 0); timeline.start(24000);
            try (var first = timeline.openReader(); var second = timeline.openReader()) {
                assertArrayEquals(read(first, 960), read(second, 960));
                clock.set(20_000_000); timeline.setPaused(true);
                clock.set(5_020_000_000L);
                try (var paused = timeline.openReader()) { assertEquals(24960, read(paused, 1)[0]); }
                timeline.setPaused(false); clock.addAndGet(20_000_000);
                try (var resumed = timeline.openReader()) { assertEquals(25920, read(resumed, 1)[0]); }
                timeline.clear();
                assertTrue(first.isClosed()); assertTrue(second.isClosed());
                assertFalse(timeline.start(24000));
                timeline.offer(ramp(48000), 0); assertTrue(timeline.start(24000));
                try (var fresh = timeline.openReader(); var linked = timeline.openReader()) {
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
            assertThrows(IllegalStateException.class, timeline::openReader);
            assertThrows(IllegalArgumentException.class, () -> timeline.offer(new short[]{1}, -1));
            timeline.offer(new short[]{1, 2}, 10);
            assertThrows(IllegalArgumentException.class, () -> timeline.offer(new short[]{3}, 9));
            timeline.start(2);
            try (var reader = timeline.openReader()) { assertThrows(IllegalArgumentException.class, () -> reader.read(ByteBuffer.allocate(3))); }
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
