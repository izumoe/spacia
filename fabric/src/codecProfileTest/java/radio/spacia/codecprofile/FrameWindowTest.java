package radio.spacia.codecprofile;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrameWindowTest {
    @Test
    void measuresIntervalsBetweenFrameStartsAndCountsPacingThresholds() {
        var window = new FrameWindow(16);
        window.frame(1_000_000, true);
        window.frame(11_000_000, true);
        window.frame(31_000_000, true);
        window.frame(71_000_000, true);
        window.frame(131_000_000, true);
        window.frame(251_000_000, true);
        var result = window.finish();
        assertEquals(5, result.count());
        assertEquals(40_000_000, result.p50Nanos());
        assertEquals(120_000_000, result.p95Nanos());
        assertEquals(120_000_000, result.p99Nanos());
        assertEquals(120_000_000, result.maxNanos());
        assertEquals(4, result.over16Millis());
        assertEquals(3, result.over33Millis());
        assertEquals(2, result.over50Millis());
        assertEquals(1, result.over100Millis());
        assertEquals(0, result.invalidFrames());
        assertEquals(0, result.overflowFrames());
    }

    @Test
    void reportsEmptyAndOneFrameWindowsWithoutInventingIntervals() {
        var window = new FrameWindow(2);
        assertEquals(0, window.finish().count());
        window.frame(100, true);
        var result = window.finish();
        assertEquals(0, result.count());
        assertEquals(0, result.p99Nanos());
        assertEquals(0, result.maxNanos());
    }

    @Test
    void keepsInvalidFrameAndOverflowEvidenceInsteadOfSilentlyDroppingIt() {
        var window = new FrameWindow(2);
        window.frame(0, false);
        window.frame(10_000_000, true);
        window.frame(30_000_000, true);
        window.frame(70_000_000, false);
        var result = window.finish();
        assertEquals(3, result.count());
        assertEquals(2, result.invalidFrames());
        assertEquals(1, result.overflowFrames());
        assertEquals(0, result.p99Nanos(), "overflowed windows must not publish partial percentiles");
        assertEquals(40_000_000, result.maxNanos());
        assertEquals(1, result.over33Millis());
    }

    @Test
    void rejectsInvalidCapacityAndBackwardsFrameTimes() {
        assertThrows(IllegalArgumentException.class, () -> new FrameWindow(0));
        var window = new FrameWindow(4);
        window.frame(123, true);
        assertThrows(IllegalArgumentException.class, () -> window.frame(122, true));
    }
}
