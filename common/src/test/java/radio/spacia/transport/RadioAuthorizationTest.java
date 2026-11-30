package radio.spacia.transport;

import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import radio.spacia.media.OpusFrame;
import static org.junit.jupiter.api.Assertions.*;

class RadioAuthorizationTest {
    @Test
    void changingTheListenerPlanRevokesAnOpenConnectionBeforeTheNextFrame() throws Exception {
        UUID lease = UUID.randomUUID(), station = UUID.randomUUID();
        var allowed = new AtomicBoolean(true);
        var capabilities = new CapabilityRegistry(4);
        var received = new LinkedBlockingQueue<OpusFrame>();
        try (var server = new MoqAudioServer(new InetSocketAddress("127.0.0.1", 0), capabilities,
                (session, requested) -> session.equals(lease) && requested.equals(station) && allowed.get(), 2);
             var client = MoqAudioClient.connect(server.address(), server.fingerprint(),
                     capabilities.issue(lease, Instant.now().plusSeconds(30)), station, received::offer)) {
            var frame = new OpusFrame(UUID.randomUUID(), 0, 0, 1, new byte[]{1, 2, 3});
            server.publish(station, frame);
            assertNotNull(received.poll(5, TimeUnit.SECONDS));
            allowed.set(false);
            server.publish(station, new OpusFrame(frame.epoch(), 1, 960, 1, new byte[]{4, 5, 6}));
            assertEquals(0, server.subscriberCount());
            assertNull(received.poll(100, TimeUnit.MILLISECONDS));
            assertThrows(java.io.IOException.class, () -> MoqAudioClient.connect(server.address(), server.fingerprint(),
                    capabilities.issue(lease, Instant.now().plusSeconds(30)), station, received::offer));
        }
    }
}
