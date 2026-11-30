package radio.spacia.codecprofile;

import java.util.Arrays;

/** Bounded frame-start intervals; overflow invalidates percentiles instead of hiding samples. */
final class FrameWindow {
    private final long[] intervals;
    private boolean started;
    private long previous, count, invalidFrames, maximum;
    private long over16Millis, over33Millis, over50Millis, over100Millis;

    FrameWindow(int capacity) {
        if (capacity <= 0) throw new IllegalArgumentException("Frame capacity must be positive");
        intervals = new long[capacity];
    }

    synchronized void frame(long now, boolean valid) {
        if (!valid) invalidFrames++;
        if (started) {
            long interval = now - previous;
            if (interval < 0) throw new IllegalArgumentException("Frame time moved backwards");
            if (count < intervals.length) intervals[(int)count] = interval;
            count++;
            maximum = Math.max(maximum, interval);
            if (interval > 16_666_667) over16Millis++;
            if (interval > 33_333_333) over33Millis++;
            if (interval > 50_000_000) over50Millis++;
            if (interval > 100_000_000) over100Millis++;
        }
        previous = now;
        started = true;
    }

    synchronized Summary finish() {
        long overflow = Math.max(0, count - intervals.length);
        long p50 = 0, p95 = 0, p99 = 0;
        if (count != 0 && overflow == 0) {
            long[] sorted = Arrays.copyOf(intervals, (int)count);
            Arrays.sort(sorted);
            p50 = percentile(sorted, 0.50);
            p95 = percentile(sorted, 0.95);
            p99 = percentile(sorted, 0.99);
        }
        return new Summary(count, p50, p95, p99, maximum, over16Millis, over33Millis,
                over50Millis, over100Millis, invalidFrames, overflow);
    }

    private static long percentile(long[] sorted, double fraction) {
        return sorted[(int)Math.ceil(sorted.length * fraction) - 1];
    }

    record Summary(long count, long p50Nanos, long p95Nanos, long p99Nanos, long maxNanos,
                   long over16Millis, long over33Millis, long over50Millis, long over100Millis,
                   long invalidFrames, long overflowFrames) {}
}
