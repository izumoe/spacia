package radio.spacia.server.ingest;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SecureHttpStreamTest {
    @Test void cancellationDoesNotWaitForAnInProgressDnsCheck() throws Exception {
        var resolving = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/audio", exchange -> { exchange.sendResponseHeaders(200, -1); exchange.close(); });
        server.start();
        try (var source = new SecureHttpStream(address -> {
                 resolving.countDown();
                 try { assertTrue(release.await(5, java.util.concurrent.TimeUnit.SECONDS)); }
                 catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new AssertionError(error); }
                 return true;
             }); var callers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            try {
                var opening = callers.submit(() -> assertThrows(java.io.IOException.class, () -> source.open(uri(server, "/audio"))));
                assertTrue(resolving.await(5, java.util.concurrent.TimeUnit.SECONDS));
                var closing = callers.submit(() -> { source.close(); return null; });
                closing.get(1, java.util.concurrent.TimeUnit.SECONDS);
                release.countDown();
                opening.get(5, java.util.concurrent.TimeUnit.SECONDS);
            } finally { release.countDown(); }
        } finally { server.stop(0); }
    }

    @Test void concurrentCloseCancelsARealHttpRequestWithoutRacingPoolShutdown() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/audio", exchange -> {
            exchange.sendResponseHeaders(200, 1);
            exchange.getResponseBody().write(1); exchange.close();
        });
        server.start();
        try (var callers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            for (int attempt = 0; attempt < 300; attempt++) {
                try (var source = new SecureHttpStream(address -> true)) {
                    source.open(uri(server, "/audio"));
                    var start = new java.util.concurrent.CyclicBarrier(2);
                    var first = callers.submit(() -> { start.await(); source.close(); return null; });
                    var second = callers.submit(() -> { start.await(); source.close(); return null; });
                    first.get(5, java.util.concurrent.TimeUnit.SECONDS);
                    second.get(5, java.util.concurrent.TimeUnit.SECONDS);
                    assertThrows(java.io.IOException.class, () -> source.open(uri(server, "/audio")));
                }
            }
        } finally { server.stop(0); }
    }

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
        try (var stream = new IcyAudioInputStream(new java.io.ByteArrayInputStream(interleaved), 5, title -> {})) {
            assertEquals("audiomusic", new String(stream.readNBytes(10), StandardCharsets.US_ASCII));
        }
        var truncated = new IcyAudioInputStream(new java.io.ByteArrayInputStream(new byte[]{1, 1}), 1, title -> {});
        assertEquals(1, truncated.read());
        assertThrows(java.io.EOFException.class, truncated::read);
    }

    @Test void skippingIcyAudioCountsOnlyAudioAndRetainsMetadataBoundaries() throws Exception {
        byte[] interleaved = new byte[5 + 1 + 16 + 5 + 1 + 16 + 3];
        System.arraycopy("audio".getBytes(StandardCharsets.US_ASCII), 0, interleaved, 0, 5);
        interleaved[5] = 1;
        System.arraycopy("music".getBytes(StandardCharsets.US_ASCII), 0, interleaved, 22, 5);
        interleaved[27] = 1;
        System.arraycopy("end".getBytes(StandardCharsets.US_ASCII), 0, interleaved, 44, 3);
        try (var stream = new IcyAudioInputStream(new java.io.ByteArrayInputStream(interleaved), 5, title -> {})) {
            assertEquals(0, stream.skip(-1));
            assertEquals(0, stream.skip(0));
            stream.skipNBytes(7);
            assertEquals("sicend", new String(stream.readAllBytes(), StandardCharsets.US_ASCII));
            assertEquals(0, stream.skip(100));
        }
    }

    @Test void detectsTaggedMp3AndAacThroughRealHttpWithIcyMetadata() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        for (String fixture : new String[]{"tone.mp3", "tone-stereo.aac"}) {
            byte[] audio;
            try (var input = getClass().getResourceAsStream("/radio/spacia/ingest/" + fixture)) { audio = input.readAllBytes(); }
            if (fixture.endsWith(".aac")) {
                var tagged = new java.io.ByteArrayOutputStream();
                tagged.write(new byte[]{'I', 'D', '3', 4, 0, 0, 0, 0, 0, 32});
                tagged.write(new byte[32]); tagged.write(audio); audio = tagged.toByteArray();
            }
            byte[] body = IcyAudioInputStreamTest.interleave(audio, 16, "StreamTitle='Björk - Jóga';");
            server.createContext("/" + fixture, exchange -> {
                assertEquals("1", exchange.getRequestHeaders().getFirst("Icy-MetaData"));
                exchange.getResponseHeaders().set("icy-metaint", "16");
                exchange.sendResponseHeaders(200, 0);
                exchange.getResponseBody().write(body); exchange.close();
            });
        }
        server.start();
        try (var source = new SecureHttpStream(address -> true)) {
            for (String fixture : new String[]{"tone.mp3", "tone-stereo.aac"}) {
                var frames = new java.util.ArrayList<radio.spacia.media.OpusFrame>();
                var stream = source.open(uri(server, "/" + fixture));
                assertEquals("", source.title());
                AudioTranscoder.transcode(stream, frames::add);
                assertTrue(frames.size() >= 48, fixture + " must survive ID3 and interleaved ICY metadata");
                assertEquals("Björk - Jóga", source.title());
            }
            source.close();
            assertEquals("", source.title());
        } finally { server.stop(0); }
    }

    @Test void reopeningWithoutMetadataOrWithAnErrorClearsThePreviousTitle() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        byte[] body = IcyAudioInputStreamTest.interleave(new byte[]{1, 2}, 1, "StreamTitle='track';");
        server.createContext("/metadata", exchange -> {
            exchange.getResponseHeaders().set("icy-metaint", "1");
            exchange.sendResponseHeaders(200, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        server.createContext("/plain", exchange -> {
            exchange.sendResponseHeaders(200, 1); exchange.getResponseBody().write(1); exchange.close();
        });
        server.createContext("/missing", exchange -> { exchange.sendResponseHeaders(404, -1); exchange.close(); });
        server.start();
        try (var source = new SecureHttpStream(address -> true)) {
            source.open(uri(server, "/metadata")).readAllBytes(); assertEquals("track", source.title());
            source.open(uri(server, "/plain")).readAllBytes(); assertEquals("", source.title());
            source.open(uri(server, "/metadata")).readAllBytes(); assertEquals("track", source.title());
            assertThrows(java.io.IOException.class, () -> source.open(uri(server, "/missing")));
            assertEquals("", source.title());
        } finally { server.stop(0); }
    }

    @Test void skippingIcyMetadataStillEnforcesUpstreamBandwidth() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/metadata", exchange -> {
            exchange.getResponseHeaders().set("icy-metaint", "1");
            exchange.sendResponseHeaders(200, 0);
            byte[] block = new byte[1 + 1 + 255 * 16];
            block[1] = (byte)255;
            try {
                for (int i = 0; i < 4096; i++) exchange.getResponseBody().write(block);
            } catch (java.io.IOException clientClosedAtLimit) {
            } finally { exchange.close(); }
        });
        server.start();
        try (var source = new SecureHttpStream(address -> true)) {
            var stream = source.open(uri(server, "/metadata"));
            assertThrows(java.io.IOException.class, () -> stream.skipNBytes(4096));
        } finally { server.stop(0); }
    }
    private static URI uri(HttpServer server, String path) { return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path); }
}
