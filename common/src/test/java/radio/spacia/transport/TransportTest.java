package radio.spacia.transport;

import org.junit.jupiter.api.Test;
import radio.spacia.media.OpusFrame;

import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class TransportTest {
    @Test
    void acceptsTheConfiguredServerSubscriptionBudget() {
        try (var server = new MoqAudioServer(new InetSocketAddress("127.0.0.1", 0),
                new CapabilityRegistry(4224), (lease, station) -> false, 4224)) {
            assertEquals(0, server.subscriberCount());
        }
    }
    private final UUID session = UUID.randomUUID();
    private final UUID station = UUID.randomUUID();

    @Test
    void framesRoundTripAndRejectMalformedSizes() {
        var frame = new OpusFrame(UUID.randomUUID(), 5, 4800, 2, new byte[]{1, 2, 3});
        var decoded = FrameWire.decode(FrameWire.encode(frame));
        assertEquals(frame.epoch(), decoded.epoch());
        assertEquals(frame.sequence(), decoded.sequence());
        assertEquals(frame.sampleTime(), decoded.sampleTime());
        assertEquals(frame.channels(), decoded.channels());
        assertArrayEquals(frame.data(), decoded.data());
        assertThrows(IllegalArgumentException.class, () -> FrameWire.decode(new byte[40]));
        byte[] trailing = java.util.Arrays.copyOf(FrameWire.encode(frame), 100);
        assertThrows(IllegalArgumentException.class, () -> FrameWire.decode(trailing));
    }

    @Test
    void capabilitiesExpireAreSingleUseAndCanBeRevoked() {
        var registry = new CapabilityRegistry(2);
        byte[] token = registry.issue(session, Instant.now().plusSeconds(30));
        assertEquals(session, registry.consumeGrant(token, Instant.now()).orElseThrow().session());
        assertTrue(registry.consumeGrant(token, Instant.now()).isEmpty());
        byte[] expired = registry.issue(session, Instant.now().plusSeconds(1));
        assertTrue(registry.consumeGrant(expired, Instant.now().plusSeconds(2)).isEmpty());
        byte[] revoked = registry.issue(session, Instant.now().plusSeconds(30));
        registry.revoke(session);
        assertTrue(registry.consumeGrant(revoked, Instant.now()).isEmpty());
    }

    @Test
    void capacityIncludesClaimedCapabilitiesAndRevocationInvalidatesTheirLease() {
        var registry = new CapabilityRegistry(1);
        byte[] token = registry.issue(session, Instant.now().plusSeconds(30));
        var grant = registry.consumeGrant(token, Instant.now()).orElseThrow();
        assertTrue(grant.valid());
        assertThrows(IllegalStateException.class, () -> registry.issue(session, Instant.now().plusSeconds(30)));
        registry.revoke(session);
        assertFalse(grant.valid());
        assertEquals(32, registry.issue(UUID.randomUUID(), Instant.now().plusSeconds(30)).length);
        assertThrows(IllegalArgumentException.class, () -> registry.issue(session, Instant.now().plusSeconds(301)));
    }

    @Test
    void realQuicAuthenticatesDeliversAndRevokes() throws Exception {
        var registry = new CapabilityRegistry(16);
        var received = new LinkedBlockingQueue<OpusFrame>();
        try (var server = new MoqAudioServer(new InetSocketAddress("127.0.0.1", 0),
                registry,
                (player, requested) -> player.equals(session) && requested.equals(station), 4)) {
            byte[] token = registry.issue(session, Instant.now().plusSeconds(30));
            try (var client = MoqAudioClient.connect(server.address(), server.fingerprint(), token, station, received::offer)) {
                assertEquals(1, server.subscriberCount());
                var frame = new OpusFrame(UUID.randomUUID(), 0, 0, 1, new byte[]{1, 2, 3});
                server.publish(station, frame);
                OpusFrame delivered = received.poll(5, TimeUnit.SECONDS);
                assertNotNull(delivered);
                assertArrayEquals(frame.data(), delivered.data());
                assertThrows(java.io.IOException.class, () -> MoqAudioClient.connect(
                        server.address(), server.fingerprint(), token, station, received::offer));
                assertThrows(java.io.IOException.class, () -> MoqAudioClient.connect(
                        server.address(), server.fingerprint(), registry.issue(session, Instant.now().plusSeconds(30)),
                        UUID.randomUUID(), received::offer));
                server.revoke(session);
                assertEquals(0, server.subscriberCount());
            }
            try (var reconnected = MoqAudioClient.connect(server.address(), server.fingerprint(),
                    registry.issue(session, Instant.now().plusSeconds(30)), station, received::offer)) {
                var next = new OpusFrame(UUID.randomUUID(), 1, 960, 2, new byte[]{3, 4, 5});
                server.publish(station, next);
                assertArrayEquals(next.data(), java.util.Objects.requireNonNull(received.poll(5, TimeUnit.SECONDS)).data());
            }
        }
    }

    @Test
    void nativeDeliveryRecoversThroughPacketLossAndJitter() throws Exception {
        var registry = new CapabilityRegistry(4);
        var received = new LinkedBlockingQueue<OpusFrame>();
        try (var server = new MoqAudioServer(new InetSocketAddress("127.0.0.1", 0), registry,
                (p, requested) -> requested.equals(station), 2);
             var network = new LossyNetwork(server.address());
             var client = MoqAudioClient.connect(network.address(), server.fingerprint(),
                     registry.issue(session, Instant.now().plusSeconds(30)), station, received::offer)) {
            UUID epoch = UUID.randomUUID();
            for (int sequence = 0; sequence < 60; sequence++) {
                server.publish(station, new OpusFrame(epoch, sequence, sequence * 960L, 1, new byte[]{1, 2, 3}));
                Thread.sleep(20);
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            long last = -1;
            while (last < 50 && System.nanoTime() < deadline) {
                var frame = received.poll(100, TimeUnit.MILLISECONDS);
                if (frame == null) continue;
                assertTrue(frame.sequence() > last);
                last = frame.sequence();
            }
            assertTrue(network.dropped.get() > 0, "The network test must drop actual QUIC packets");
            assertTrue(last >= 50, "Playback should advance to recent audio despite loss");
        }
    }

    @Test
    void wrongCertificateIsRejectedAndServerPortIsReleased() throws Exception {
        var registry = new CapabilityRegistry(4);
        InetSocketAddress address;
        try (var server = new MoqAudioServer(new InetSocketAddress("127.0.0.1", 0),
                registry, (p, s) -> true, 2)) {
            address = server.address();
            byte[] wrong = server.fingerprint();
            wrong[0] ^= 1;
            assertThrows(java.io.IOException.class, () -> MoqAudioClient.connect(address, wrong,
                    registry.issue(session, Instant.now().plusSeconds(30)), station, f -> {}));
        }
        try (var socket = new java.net.DatagramSocket(address)) {
            assertEquals(address.getPort(), socket.getLocalPort());
        }
    }

    /** Real UDP forwarding with a bounded kernel queue and deterministic loss/delay. */
    private static final class LossyNetwork implements AutoCloseable {
        private final java.net.DatagramSocket socket = new java.net.DatagramSocket(new InetSocketAddress("127.0.0.1", 0));
        private final java.util.concurrent.atomic.AtomicInteger dropped = new java.util.concurrent.atomic.AtomicInteger();
        private final Thread forwarding;

        LossyNetwork(InetSocketAddress upstream) throws java.net.SocketException {
            forwarding = Thread.ofPlatform().daemon().name("moq-test-lossy-network").start(() -> {
                java.net.SocketAddress client = null;
                byte[] data = new byte[65536];
                int count = 0;
                try {
                    while (!socket.isClosed()) {
                        var packet = new java.net.DatagramPacket(data, data.length);
                        socket.receive(packet);
                        var target = packet.getSocketAddress().equals(upstream) ? client : upstream;
                        if (!packet.getSocketAddress().equals(upstream)) client = packet.getSocketAddress();
                        if (++count % 23 == 0) { dropped.incrementAndGet(); continue; }
                        if (count % 7 == 0) Thread.sleep(3);
                        if (target != null) socket.send(new java.net.DatagramPacket(data, packet.getLength(), target));
                    }
                } catch (java.io.IOException | InterruptedException expectedOnClose) {
                    if (expectedOnClose instanceof InterruptedException) Thread.currentThread().interrupt();
                }
            });
        }

        InetSocketAddress address() { return new InetSocketAddress("127.0.0.1", socket.getLocalPort()); }

        @Override public void close() throws InterruptedException {
            socket.close();
            forwarding.join(2000);
            assertFalse(forwarding.isAlive());
        }
    }

}
