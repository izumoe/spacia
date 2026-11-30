package radio.spacia.server.ingest;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IngestServiceTest {
    @Test void realChunkedHttpMp3CompletesWithEncodedFrames() throws Exception {
        byte[] mp3;
        try (var resource = getClass().getResourceAsStream("/radio/spacia/ingest/tone.mp3")) { mp3 = resource.readAllBytes(); }
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/audio", exchange -> {
            exchange.sendResponseHeaders(200, 0); exchange.getResponseBody().write(mp3); exchange.close();
        });
        server.start();
        try (var service = new IngestService(1, () -> new SecureHttpStream(address -> true))) {
            var frames = new java.util.ArrayList<radio.spacia.media.OpusFrame>();
            var playback = service.start(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/audio"), frames::add);
            playback.completion().get(5, TimeUnit.SECONDS);
            assertTrue(frames.size() >= 50);
            assertEquals(0, frames.getFirst().sequence());
            assertEquals((frames.size() - 1) * 960L, frames.getLast().sampleTime());
            playback.close();
        } finally { server.stop(0); }
    }
    @Test void completionCallbackCanStartReplacementWithoutSpuriousSaturation() throws Exception {
        byte[] mp3;
        try (var resource = getClass().getResourceAsStream("/radio/spacia/ingest/tone.mp3")) { mp3 = resource.readAllBytes(); }
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/audio", exchange -> { exchange.sendResponseHeaders(200, mp3.length); exchange.getResponseBody().write(mp3); exchange.close(); });
        server.start();
        try (var service = new IngestService(1, () -> new SecureHttpStream(address -> true))) {
            var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/audio");
            var callback = new CountDownLatch(1);
            var first = service.start(uri, frame -> { try { callback.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
            var replacement = first.completion().thenCompose(ignored -> service.start(uri, f -> {}).completion());
            callback.countDown();
            replacement.get(5, TimeUnit.SECONDS);
        } finally { server.stop(0); }
    }
    @Test void cancelsBlockedReadAndRejectsUseAfterClose() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/stall", exchange -> {
            exchange.sendResponseHeaders(200, 0); exchange.getResponseBody().write(0); exchange.getResponseBody().flush(); entered.countDown();
            try { release.await(10, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            exchange.close();
        });
        server.start();
        var service = new IngestService(1, () -> new SecureHttpStream(address -> true));
        try {
            var playback = service.start(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/stall"), f -> fail());
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertThrows(RejectedExecutionException.class, () -> service.start(URI.create("http://example.com/"), f -> fail()));
            playback.close();
            assertThrows(CancellationException.class, () -> playback.completion().get(2, TimeUnit.SECONDS));
        } finally { service.close(); release.countDown(); server.stop(0); }
        assertThrows(IllegalStateException.class, () -> service.start(URI.create("http://example.com/"), f -> fail()));
    }
}
