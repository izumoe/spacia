package radio.spacia.server.ingest;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;
import radio.spacia.client.audio.PcmBuffer;
import radio.spacia.client.audio.PcmInput;
import radio.spacia.client.audio.PcmTimeline;
import radio.spacia.integration.FramePcmDecoder;
import radio.spacia.media.OpusFrame;
import radio.spacia.radio.SpeakerChannel;
import radio.spacia.transport.*;
import static org.junit.jupiter.api.Assertions.*;

class StreamingPathTest {
    @Test
    void stereoChannelsStayIndependentThroughHttpTranscodingAndMoqDelivery() throws Exception {
        byte[] audio;
        try (var input = getClass().getResourceAsStream("/radio/spacia/ingest/tone-split.aac")) { audio = input.readAllBytes(); }
        var http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        http.createContext("/stereo", exchange -> {
            exchange.sendResponseHeaders(200, audio.length);
            try (var output = exchange.getResponseBody()) { output.write(audio); }
        });
        http.start();
        UUID session = UUID.randomUUID(), station = UUID.randomUUID();
        var capabilities = new CapabilityRegistry(1);
        var received = new ArrayBlockingQueue<OpusFrame>(75);
        try (var timeline = new PcmTimeline(72000);
             var decoder = new FramePcmDecoder(timeline);
             var relay = new MoqAudioServer(new InetSocketAddress("127.0.0.1", 0), capabilities,
                     (s, t) -> session.equals(s) && station.equals(t), 1);
             var ingest = new IngestService(1, () -> new SecureHttpStream(InetAddress::isLoopbackAddress));
             var client = MoqAudioClient.connect(relay.address(), relay.fingerprint(),
                     capabilities.issue(session, Instant.now().plusSeconds(30)), station, received::offer);
             var stream = ingest.start(URI.create("http://127.0.0.1:" + http.getAddress().getPort() + "/stereo"), frame -> {
                 relay.publish(station, frame); LockSupport.parkNanos(20_000_000);
             })) {
            for (int i = 0; i < 35; i++) {
                var frame = received.poll(5, TimeUnit.SECONDS);
                assertNotNull(frame, "The real HTTP-to-moq path must deliver stereo audio");
                assertEquals(2, frame.channels());
                assertTrue(decoder.accept(frame));
            }
            assertTrue(timeline.start(24000));
            long generation = timeline.generation();
            try (var left = timeline.openReader(SpeakerChannel.LEFT); var right = timeline.openReader(SpeakerChannel.RIGHT)) {
                assertEquals(440, frequency(left), 10, "left speaker must receive the left source channel");
                assertEquals(880, frequency(right), 10, "right speaker must receive the right source channel");
                assertEquals(generation, timeline.generation(), "Both channels must share one uninterrupted media clock");
            }
            assertEquals(1, relay.subscriberCount(), "A stereo pair shares one station connection");
        } finally { http.stop(0); }
    }

    private static double frequency(PcmInput input) {
        var pcm = ByteBuffer.allocate(19200).order(ByteOrder.nativeOrder());
        input.read(pcm); pcm.flip();
        int crossings = 0;
        long energy = 0;
        short previous = 0;
        while (pcm.hasRemaining()) {
            short sample = pcm.getShort();
            if (previous <= 0 && sample > 0) crossings++;
            energy += (long)sample * sample; previous = sample;
        }
        assertTrue(energy / 9600 > 100000, "Selected channel must contain audible decoded PCM");
        return crossings * 48000.0 / 9600;
    }

    @ParameterizedTest @ValueSource(strings = {"tone.mp3", "tone-stereo.aac", "tone-he.aac", "tone-he-v2.aac"})
    void httpAudioTravelsThroughMoqLiteAndDecodesToBoundedPcm(String resource) throws Exception {
        byte[] audio;
        try (var input = getClass().getResourceAsStream("/radio/spacia/ingest/" + resource)) { audio = input.readAllBytes(); }
        var http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        http.createContext("/radio", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/octet-stream");
            exchange.sendResponseHeaders(200, 0);
            try (var output = exchange.getResponseBody()) {
                for (int i = 0; i < 20; i++) { output.write(audio); output.flush(); }
            } catch (java.io.IOException ignored) { }
        });
        http.start();
        var registry = new CapabilityRegistry(16);
        UUID session = UUID.randomUUID(), station = UUID.randomUUID();
        var pcm = new PcmBuffer(72000);
        var decoded = new CountDownLatch(25);
        var failure = new AtomicReference<Throwable>();
        try (var relay = new MoqAudioServer(new InetSocketAddress("127.0.0.1", 0), registry,
                     (s, t) -> s.equals(session) && t.equals(station), 2);
             var decoder = new FramePcmDecoder(pcm);
             var ingest = new IngestService(1, () -> new SecureHttpStream(address -> address.isLoopbackAddress()))) {
            byte[] token = registry.issue(session, Instant.now().plusSeconds(60));
            try (var client = MoqAudioClient.connect(relay.address(), relay.fingerprint(), token, station, frame -> {
                try { if (decoder.accept(frame)) decoded.countDown(); }
                catch (Throwable error) { failure.compareAndSet(null, error); }
            }); var stream = ingest.start(URI.create("http://127.0.0.1:" + http.getAddress().getPort() + "/radio"), frame -> {
                relay.publish(station, frame);
                LockSupport.parkNanos(20_000_000);
            })) {
                assertTrue(decoded.await(15, TimeUnit.SECONDS), "No decoded audio received through moq-lite");
                assertNull(failure.get());
                assertTrue(pcm.queuedSamples() >= 25 * 960);
                assertTrue(pcm.queuedSamples() <= 72000);
                relay.revoke(session);
            }
        } finally { pcm.close(); http.stop(0); }
    }
}
