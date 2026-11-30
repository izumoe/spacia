package radio.spacia.server.ingest;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class IngestServiceTest {
    @ParameterizedTest @ValueSource(strings = {"tone.mp3", "tone-stereo.aac"})
    void exposesTitleDuringPlaybackAndClearsItOnCompletionOrCancellation(String name) throws Exception {
        byte[] audio;
        try (var resource = getClass().getResourceAsStream("/radio/spacia/ingest/" + name)) { audio = resource.readAllBytes(); }
        byte[] body = IcyAudioInputStreamTest.interleave(audio, 16, "StreamTitle='Artist - Track';");
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/audio", exchange -> {
            exchange.getResponseHeaders().set("icy-metaint", "16");
            exchange.sendResponseHeaders(200, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        server.start();
        try (var service = new IngestService(1, () -> new SecureHttpStream(address -> true))) {
            var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/audio");
            for (boolean cancel : new boolean[]{false, true}) {
                var entered = new CountDownLatch(1);
                var release = new CountDownLatch(1);
                var playback = service.start(uri, frame -> {
                    entered.countDown();
                    try { assertTrue(release.await(5, TimeUnit.SECONDS)); }
                    catch (InterruptedException error) { Thread.currentThread().interrupt(); }
                });
                try {
                    assertTrue(entered.await(5, TimeUnit.SECONDS));
                    assertEquals("Artist - Track", playback.title());
                    if (cancel) {
                        playback.close();
                        assertEquals("", playback.title());
                    }
                } finally { release.countDown(); }
                if (!cancel) playback.completion().get(5, TimeUnit.SECONDS);
                assertEquals("", playback.title());
            }
        } finally { server.stop(0); }
    }

    @ParameterizedTest @ValueSource(strings = {"tone.mp3", "tone-stereo.aac", "tone-mono.aac", "tone-he.aac", "tone-he-v2.aac"})
    void realChunkedHttpAudioCompletesWithEncodedFrames(String name) throws Exception {
        byte[] audio;
        try (var resource = getClass().getResourceAsStream("/radio/spacia/ingest/" + name)) { audio = resource.readAllBytes(); }
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/audio", exchange -> {
            exchange.sendResponseHeaders(200, 0); exchange.getResponseBody().write(audio); exchange.close();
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
    @ParameterizedTest @ValueSource(strings = {"tone.mp3", "tone-stereo.aac"})
    void nativeLinkFailureCompletesExceptionallyAndReleasesItsSlot(String name) throws Exception {
        byte[] audio;
        try (var resource = getClass().getResourceAsStream("/radio/spacia/ingest/" + name)) { audio = resource.readAllBytes(); }
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/audio", exchange -> {
            exchange.sendResponseHeaders(200, audio.length); exchange.getResponseBody().write(audio); exchange.close();
        });
        server.start();
        try (var service = new IngestService(1, () -> new SecureHttpStream(address -> true))) {
            var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/audio");
            var playback = service.start(uri, frame -> { throw new UnsatisfiedLinkError("private native diagnostic"); });
            var failure = assertThrows(ExecutionException.class, () -> playback.completion().get(2, TimeUnit.SECONDS));
            assertInstanceOf(java.io.IOException.class, failure.getCause());
            assertEquals("Audio ingest failed: UnsatisfiedLinkError", failure.getCause().getMessage());
            service.start(uri, frame -> {}).completion().get(2, TimeUnit.SECONDS);
        } finally { server.stop(0); }
    }
    @Test void cancellingQueuedReplacementReleasesItsSlotAndQueueEntry() throws Exception {
        byte[] mp3;
        try (var resource = getClass().getResourceAsStream("/radio/spacia/ingest/tone.mp3")) { mp3 = resource.readAllBytes(); }
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var requests = new java.util.concurrent.atomic.AtomicInteger();
        server.createContext("/audio", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(200, mp3.length); exchange.getResponseBody().write(mp3); exchange.close();
        });
        server.start();
        try (var service = new IngestService(1, () -> new SecureHttpStream(address -> true))) {
            var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/audio");
            var release = new CountDownLatch(1);
            var first = service.start(uri, frame -> {
                try { release.await(5, TimeUnit.SECONDS); }
                catch (InterruptedException error) { Thread.currentThread().interrupt(); }
            });
            var replacement = first.completion().thenCompose(ignored -> {
                // The only worker is inside this callback, so the cancelled playback cannot start.
                var queued = service.start(uri, frame -> fail("Cancelled queued playback ran"));
                queued.close(); queued.close();
                assertTrue(queued.completion().isCancelled());
                return service.start(uri, frame -> {}).completion();
            });
            release.countDown();
            replacement.get(5, TimeUnit.SECONDS);
            assertEquals(2, requests.get());
        } finally { server.stop(0); }
    }
    @Test void cancellingRunningPlaybackKeepsItsSlotUntilItsWorkerExits() throws Exception {
        byte[] mp3;
        try (var resource = getClass().getResourceAsStream("/radio/spacia/ingest/tone.mp3")) { mp3 = resource.readAllBytes(); }
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/audio", exchange -> { exchange.sendResponseHeaders(200, mp3.length); exchange.getResponseBody().write(mp3); exchange.close(); });
        server.start();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var service = new IngestService(1, () -> new SecureHttpStream(address -> true))) {
            var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/audio");
            var playback = service.start(uri, frame -> {
                entered.countDown();
                boolean interrupted = false;
                while (true) {
                    try { if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("Worker was not released"); break; }
                    catch (InterruptedException error) { interrupted = true; }
                }
                if (interrupted) Thread.currentThread().interrupt();
            });
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            playback.close();
            assertTrue(playback.completion().isCancelled());
            assertThrows(RejectedExecutionException.class, () -> service.start(uri, frame -> fail()));
        } finally { release.countDown(); server.stop(0); }
    }
    @ParameterizedTest @ValueSource(strings = {"tone.mp3", "tone-stereo.aac"})
    void cancelsBlockedReadAndRejectsUseAfterClose(String name) throws Exception {
        byte[] prefix;
        try (var resource = getClass().getResourceAsStream("/radio/spacia/ingest/" + name)) { prefix = resource.readNBytes(12); }
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/stall", exchange -> {
            exchange.sendResponseHeaders(200, 0); exchange.getResponseBody().write(prefix); exchange.getResponseBody().flush(); entered.countDown();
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
