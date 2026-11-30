package radio.spacia.integration.client;

import java.util.concurrent.TimeUnit;

/** Client-thread retry budget; one pending station survives an outage without queued work. */
final class PlaybackRetry {
    private int attempts;
    private boolean waiting;
    private long retryAt;

    void failed(long now) {
        if (waiting) return;
        waiting = true;
        retryAt = now + delay();
    }

    void connecting() { waiting = false; }
    void succeeded() { attempts = 0; waiting = false; }

    boolean retry(long now) {
        if (!waiting || now < retryAt) return false;
        attempts = Math.min(5, attempts + 1);
        retryAt = now + delay();
        return true;
    }

    private long delay() { return TimeUnit.SECONDS.toNanos(Math.min(30, 1L << attempts)); }
}
