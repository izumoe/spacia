package radio.spacia.server.ingest;

import java.net.URI;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

/** Optional external-network smoke; encoded frames are discarded, never stored or broadcast. */
@EnabledIfEnvironmentVariable(named = "SPATIAL_RADIO_LIVE_SMOKE", matches = "true")
class LiveIngestTest {
    @ParameterizedTest @ValueSource(strings = {"fip-midfi.mp3", "fip-hifi.aac", "fip-lofi.aac"})
    void securelyFetchesAndEncodesLiveAudioAndCancels(String path) throws Exception {
        var received = new AtomicInteger();
        var ready = new CountDownLatch(1);
        try (var service = new IngestService(1)) {
            var playback = service.start(URI.create("https://icecast.radiofrance.fr/" + path), frame -> {
                assertEquals(received.getAndIncrement() * 960L, frame.sampleTime());
                if (received.get() >= 250) ready.countDown();
            });
            try {
                assertTrue(ready.await(20, TimeUnit.SECONDS), "five seconds of live audio must encode before deadline");
            } finally { playback.close(); }
            assertTrue(playback.completion().isCancelled());
        }
    }
}
