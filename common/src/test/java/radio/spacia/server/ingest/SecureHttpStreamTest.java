package radio.spacia.server.ingest;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SecureHttpStreamTest {
    @Test void productionPolicyBlocksLoopbackBeforeConnecting() throws Exception {
        try (var source = new SecureHttpStream()) {
            assertThrows(java.io.IOException.class, () -> source.open(URI.create("http://127.0.0.1:1/live")));
        }
    }
    @Test void numericAndMappedLoopbackCannotReachHttpServer() throws Exception {
        var requests = new java.util.concurrent.atomic.AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/live", e -> { requests.incrementAndGet(); e.sendResponseHeaders(200, -1); e.close(); });
        server.start();
        try (var source = new SecureHttpStream()) {
            for (String host : new String[]{"127.0.0.1", "[::ffff:127.0.0.1]", "localhost"}) {
                assertThrows(java.io.IOException.class, () -> source.open(URI.create("http://" + host + ":" + server.getAddress().getPort() + "/live")));
            }
            assertEquals(0, requests.get());
        } finally { server.stop(0); }
    }
    @Test void followsBoundedRedirectsAndReadsChunkedBodies() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/redirect", e -> { e.getResponseHeaders().set("Location", "/live"); e.sendResponseHeaders(302, -1); e.close(); });
        server.createContext("/live", e -> { e.sendResponseHeaders(200, 0); e.getResponseBody().write("audio".getBytes(StandardCharsets.US_ASCII)); e.close(); });
        server.createContext("/loop", e -> { e.getResponseHeaders().set("Location", "/loop"); e.sendResponseHeaders(302, -1); e.close(); });
        server.start();
        try (var source = new SecureHttpStream(address -> true)) {
            assertEquals("audio", new String(source.open(uri(server, "/redirect")).readAllBytes(), StandardCharsets.US_ASCII));
            assertThrows(java.io.IOException.class, () -> source.open(uri(server, "/loop")));
        } finally { server.stop(0); }
    }
    @Test void revalidatesRedirectAddressesBeforeAnySecondRequest() throws Exception {
        var requests = new java.util.concurrent.atomic.AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/redirect", e -> {
            requests.incrementAndGet();
            e.getResponseHeaders().set("Location", "http://127.0.0.2:" + server.getAddress().getPort() + "/live");
            e.sendResponseHeaders(302, -1); e.close();
        });
        server.start();
        try (var source = new SecureHttpStream(address -> address.getHostAddress().equals("127.0.0.1"))) {
            assertThrows(java.io.IOException.class, () -> source.open(uri(server, "/redirect")));
            assertEquals(1, requests.get());
        } finally { server.stop(0); }
    }
    @Test void rejectsErrorWithoutDrainingAnUnendingBody() throws Exception {
        var release = new java.util.concurrent.CountDownLatch(1);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/error", e -> {
            e.sendResponseHeaders(503, 0); e.getResponseBody().write(1); e.getResponseBody().flush();
            try { release.await(5, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            e.close();
        });
        server.start();
        try (var source = new SecureHttpStream(address -> true)) {
            assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), () -> assertThrows(java.io.IOException.class, () -> source.open(uri(server, "/error"))));
        } finally { release.countDown(); server.stop(0); }
    }
    @Test void stripsIcyMetadataAndRejectsTruncation() throws Exception {
        byte[] interleaved = new byte[5 + 1 + 16 + 5];
        System.arraycopy("audio".getBytes(StandardCharsets.US_ASCII), 0, interleaved, 0, 5);
        interleaved[5] = 1;
        System.arraycopy("music".getBytes(StandardCharsets.US_ASCII), 0, interleaved, 22, 5);
        try (var stream = new IcyAudioInputStream(new java.io.ByteArrayInputStream(interleaved), 5)) {
            assertEquals("audiomusic", new String(stream.readNBytes(10), StandardCharsets.US_ASCII));
        }
        var truncated = new IcyAudioInputStream(new java.io.ByteArrayInputStream(new byte[]{1, 1}), 1);
        assertEquals(1, truncated.read());
        assertThrows(java.io.EOFException.class, truncated::read);
    }
    private static URI uri(HttpServer server, String path) { return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path); }
}
