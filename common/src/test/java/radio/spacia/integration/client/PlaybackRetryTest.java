package radio.spacia.integration.client;

import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlaybackRetryTest {
    @Test
    void retriesAnUnansweredRefreshWithCappedBackoff() {
        var retry = new PlaybackRetry();
        assertFalse(retry.retry(0));
        retry.failed(0);
        assertFalse(retry.retry(seconds(1) - 1));
        long now = seconds(1);
        for (int delay : new int[]{2, 4, 8, 16, 30, 30, 30}) {
            assertTrue(retry.retry(now));
            assertFalse(retry.retry(now));
            assertFalse(retry.retry(now + seconds(delay) - 1));
            now += seconds(delay);
        }
    }

    @Test
    void aFreshCapabilitySuspendsRefreshRequestsUntilConnectFails() {
        var retry = new PlaybackRetry();
        retry.failed(0);
        assertTrue(retry.retry(seconds(1)));
        retry.connecting();
        assertFalse(retry.retry(seconds(100)));
        retry.failed(seconds(100));
        assertFalse(retry.retry(seconds(102) - 1));
        assertTrue(retry.retry(seconds(102)));
    }

    @Test
    void receivingAudioResetsBackoffForTheNextOutage() {
        var retry = new PlaybackRetry();
        retry.failed(0);
        assertTrue(retry.retry(seconds(1)));
        assertTrue(retry.retry(seconds(3)));
        retry.succeeded();
        assertFalse(retry.retry(seconds(100)));
        retry.failed(seconds(100));
        assertFalse(retry.retry(seconds(101) - 1));
        assertTrue(retry.retry(seconds(101)));
    }

    @Test
    void repeatedFailureNotificationsDoNotPostponeTheNextRequest() {
        var retry = new PlaybackRetry();
        retry.failed(0);
        retry.failed(seconds(1) - 1);
        assertTrue(retry.retry(seconds(1)));
    }

    private static long seconds(long amount) { return TimeUnit.SECONDS.toNanos(amount); }
}
