package radio.spacia.client.radio;

import radio.spacia.GameTestNetwork;
import java.net.InetSocketAddress;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.time.Instant;
import java.util.Map;
import java.util.List;
import radio.spacia.client.audio.PcmSound;
import radio.spacia.client.audio.PcmTimeline;
import radio.spacia.client.audio.SpatialAudio;
import radio.spacia.codecs.OpusCodec;
import radio.spacia.media.OpusFrame;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.chat.Component;
import radio.spacia.integration.client.RadioStreamClient;
import radio.spacia.protocol.RadioBootstrap;
import radio.spacia.protocol.RadioVoice;
import radio.spacia.protocol.StationPlayback;
import radio.spacia.protocol.PlaybackStatus;
import radio.spacia.protocol.StationStatus;
import radio.spacia.radio.SpeakerChannel;
import radio.spacia.transport.CapabilityRegistry;
import radio.spacia.transport.MoqAudioServer;

public final class RadioPlaybackLifecycleGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create();
             var endpoint = new MoqAudioServer(new InetSocketAddress("127.0.0.1", 0), new CapabilityRegistry(1), (lease, station) -> false, 1)) {
            var notified = new AtomicBoolean();
            String expected = Component.translatable("spatial_radio.error.station_unavailable").getString();
            var bootstrap = new RadioBootstrap("127.0.0.1", endpoint.address().getPort(), endpoint.fingerprint(), new byte[32], UUID.randomUUID(), 0, 0, 0);
            context.runOnClient(client -> {
                client.gui.getChat().setVisibleMessageFilter(message -> {
                    if (message.content().getString().equals(expected)) notified.set(true);
                    return true;
                });
                RadioStreamClient.accept(new StationPlayback(bootstrap));
                RadioStreamClient.accept(new RadioVoice(UUID.randomUUID(), bootstrap.station(), 0, 0, 0, 100, -1, SpeakerChannel.MONO, 0));
            });
            try { context.waitFor(client -> notified.get(), 200); }
            finally {
                context.runOnClient(client -> {
                    RadioStreamClient.stop();
                    client.gui.getChat().setVisibleMessageFilter(message -> true);
                });
            }
        }
        recoversAfterNativeDisconnect(context);
        radio.spacia.GameTestCompletion.passed(getClass());
    }

    private static void recoversAfterNativeDisconnect(ClientGameTestContext context) {
        UUID station = UUID.randomUUID(), lease = UUID.randomUUID(), radio = UUID.randomUUID();
        var capabilities = new CapabilityRegistry(2);
        try (var world = context.worldBuilder().create();
             var endpoint = new MoqAudioServer(new InetSocketAddress("127.0.0.1", 0), capabilities,
                     (requestedLease, requestedStation) -> lease.equals(requestedLease) && station.equals(requestedStation), 1);
             var transmitter = Executors.newSingleThreadScheduledExecutor()) {
            world.getServer().runCommand("gamemode creative @p");
            world.getServer().runCommand("tp @p 0.5 101 1.5");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            byte[] opus;
            try (var encoder = new OpusCodec.Encoder(1, 64000)) {
                short[] tone = new short[960];
                for (int i = 0; i < tone.length; i++) tone[i] = (short)(6000 * Math.sin(2 * Math.PI * 400 * i / 48000));
                opus = encoder.encode(tone);
            }
            UUID epoch = UUID.randomUUID();
            long[] sequence = {0};
            transmitter.scheduleAtFixedRate(() -> {
                long number = sequence[0]++;
                endpoint.publish(station, new OpusFrame(epoch, number, number * 960, 1, opus));
            }, 0, 20, TimeUnit.MILLISECONDS);
            context.runOnClient(client -> {
                RadioStreamClient.accept(new StationPlayback(bootstrap(endpoint, capabilities, lease, station)));
                RadioStreamClient.accept(new RadioVoice(radio, station, 0.5, 102.5, 0.5, 100, 0, SpeakerChannel.LEFT, 0));
            });
            context.waitFor(client -> activeSound() != null, 200);
            context.runOnClient(client -> check(RadioStreamClient.status(radio, station, true) == PlaybackStatus.PLAYING, "Playing audio did not report Playing"));
            var original = context.computeOnClient(client -> activeSound());
            Object session = context.computeOnClient(client -> session(station));
            PcmTimeline timeline = (PcmTimeline)field(session, "timeline");
            long generation = timeline.generation();
            context.runOnClient(client -> RadioStreamClient.accept(new RadioVoice(radio, station, 0.5, 102.5, 0.5, 100, 0, SpeakerChannel.RIGHT, 0)));
            context.waitFor(client -> original.isStopped() && activeSound() != null && activeSound() != original, 200);
            context.runOnClient(client -> {
                check(session(station) == session && timeline.generation() == generation, "Channel selection replaced the station clock");
                check(endpoint.subscriberCount() == 1, "Channel selection changed the native subscription");
            });
            var beforeTilt = context.computeOnClient(client -> activeSound());
            context.runOnClient(client -> RadioStreamClient.accept(new RadioVoice(radio, station, 0.5, 102.5, 0.5, 100, 0, SpeakerChannel.RIGHT, 2)));
            context.waitFor(client -> beforeTilt.isStopped() && activeSound() != null && activeSound() != beforeTilt, 200);
            context.runOnClient(client -> {
                check(session(station) == session && timeline.generation() == generation, "Wall aiming replaced the station clock");
                check(endpoint.subscriberCount() == 1, "Wall aiming changed the native subscription");
            });
            var first = context.computeOnClient(client -> activeSound());
            endpoint.revoke(lease);
            context.waitFor(client -> first.isStopped() && SpatialAudio.musicGain() == 1
                    && RadioStreamClient.status(radio, station, true) == PlaybackStatus.RECONNECTING, 200);
            context.runOnClient(client -> {
                check(session(station) == session && !timeline.isClosed(), "A dropped media connection discarded the station");
                RadioStreamClient.accept(new StationStatus(station, PlaybackStatus.UNAVAILABLE));
                check(RadioStreamClient.status(radio, station, true) == PlaybackStatus.UNAVAILABLE, "Upstream failure did not reach playback status");
                check(RadioStreamClient.status(radio, station, false) == PlaybackStatus.OFF, "An off speaker displayed an upstream failure");
                RadioStreamClient.accept(new StationStatus(station, PlaybackStatus.BUFFERING));
                RadioStreamClient.accept(new StationPlayback(bootstrap(endpoint, capabilities, lease, station)));
            });
            context.waitFor(client -> activeSound() != null && activeSound() != first, 200);
            context.runOnClient(client -> {
                check(session(station) == session && field(session, "timeline") == timeline, "Renewal replaced the shared station clock");
                RadioStreamClient.stopStation(station);
            });
            context.waitFor(client -> activeSound() == null && endpoint.subscriberCount() == 0, 200);
            context.waitTicks(40);
            context.runOnClient(client -> check(session(station) == null && timeline.isClosed(), "A stopped station was revived by stale work"));
            transmitter.shutdownNow();
        } finally { context.runOnClient(client -> RadioStreamClient.stop()); }
    }

    private static RadioBootstrap bootstrap(MoqAudioServer endpoint, CapabilityRegistry capabilities, UUID lease, UUID station) {
        return new RadioBootstrap("127.0.0.1", endpoint.address().getPort(), endpoint.fingerprint(),
                capabilities.issue(lease, Instant.now().plusSeconds(30)), station, 0, 0, 0);
    }

    private static Object session(UUID station) { return ((Map<?, ?>)field(RadioStreamClient.class, "STATIONS")).get(station); }

    private static PcmSound activeSound() {
        for (var source : (List<?>)field(SpatialAudio.class, "SOURCES")) {
            var sound = (PcmSound)source;
            if (!sound.isStopped() && net.minecraft.client.Minecraft.getInstance().getSoundManager().isActive(sound)) return sound;
        }
        return null;
    }

    private static Object field(Object object, String name) {
        try {
            var field = (object instanceof Class<?> type ? type : object.getClass()).getDeclaredField(name);
            field.setAccessible(true);
            return field.get(object instanceof Class<?> ? null : object);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
