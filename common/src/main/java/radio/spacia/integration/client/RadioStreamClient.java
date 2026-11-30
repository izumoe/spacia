package radio.spacia.integration.client;

import java.net.InetSocketAddress;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import radio.spacia.client.audio.PcmSound;
import radio.spacia.client.audio.PcmTimeline;
import radio.spacia.client.audio.SpatialAudio;
import radio.spacia.integration.FramePcmDecoder;
import radio.spacia.media.OpusFrame;
import radio.spacia.protocol.RadioBootstrap;
import radio.spacia.protocol.RadioGain;
import radio.spacia.protocol.RadioVoice;
import radio.spacia.protocol.StationPlayback;
import radio.spacia.transport.MoqAudioClient;

/** One subscription, decoder and playback clock per station, with independent emitter readers. */
public final class RadioStreamClient {
    private static final UUID DEBUG = new UUID(0, 0);
    private static final int PREBUFFER = 24000;
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(5, 5, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8), task -> {
                Thread thread = new Thread(task, "Spatial Radio playback"); thread.setDaemon(true); return thread;
            });
    private static final Map<UUID, Session> STATIONS = new ConcurrentHashMap<>();
    private static final Map<UUID, Voice> VOICES = new HashMap<>();
    private static final Set<UUID> GAME_STATIONS = new HashSet<>();
    private static UUID debugStation;

    public static void accept(RadioBootstrap bootstrap) {
        stopDebug();
        if (startStation(bootstrap) == null) return;
        debugStation = bootstrap.station();
        VOICES.put(DEBUG, new Voice(new RadioVoice(DEBUG, bootstrap.station(), bootstrap.x(), bootstrap.y(), bootstrap.z(), 100, -1)));
    }

    public static void accept(StationPlayback playback) {
        UUID station = playback.bootstrap().station();
        if (!GAME_STATIONS.contains(station) && GAME_STATIONS.size() >= 4) return;
        if (startStation(playback.bootstrap()) != null) GAME_STATIONS.add(station);
    }

    private static Session startStation(RadioBootstrap bootstrap) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.getConnection() == null) return null;
        Session previous = STATIONS.remove(bootstrap.station());
        if (previous != null) previous.cancel();
        stopSounds(bootstrap.station());
        if (STATIONS.size() >= 5) return null;
        String host = bootstrap.host();
        if (host.isEmpty()) {
            var remote = minecraft.getConnection().getConnection().getRemoteAddress();
            host = remote instanceof InetSocketAddress address ? address.getHostString() : "127.0.0.1";
        }
        Session session = new Session(bootstrap, host);
        STATIONS.put(bootstrap.station(), session);
        WORKER.purge();
        try { session.task = WORKER.submit(session); }
        catch (java.util.concurrent.RejectedExecutionException error) {
            session.cancel(); STATIONS.remove(bootstrap.station(), session);
            if (minecraft.player != null) minecraft.player.sendSystemMessage(Component.translatable("spatial_radio.error.station_unavailable"));
            return null;
        }
        return session;
    }

    public static void accept(RadioVoice definition) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.getConnection() == null) return;
        Voice voice = VOICES.get(definition.radio());
        if (voice == null) {
            int gameVoices = VOICES.size() - (VOICES.containsKey(DEBUG) ? 1 : 0);
            if (!definition.radio().equals(DEBUG) && gameVoices >= 32) return;
            VOICES.put(definition.radio(), new Voice(definition));
        } else if (voice.level != minecraft.level || voice.player != minecraft.player) {
            voice.stop();
            VOICES.put(definition.radio(), new Voice(definition));
        } else {
            if (!sameEmitter(voice.definition, definition)) voice.stop();
            voice.definition = definition;
            if (voice.sound != null) voice.sound.setRadioVolume(definition.volume());
        }
    }

    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        for (var iterator = VOICES.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next(); var voice = entry.getValue();
            if (voice.level != minecraft.level || voice.player != minecraft.player) {
                voice.stop(); iterator.remove();
                if (entry.getKey().equals(DEBUG)) debugStation = null;
            }
        }
        long now = System.nanoTime();
        for (var session : STATIONS.values()) {
            if (minecraft.level != session.level || minecraft.player != session.player) {
                UUID station = session.bootstrap.station();
                if (STATIONS.remove(station, session)) {
                    session.cancel(); stopSounds(station); GAME_STATIONS.remove(station);
                    if (station.equals(debugStation)) { stop(DEBUG); debugStation = null; }
                }
                continue;
            }
            if (session.cancelled) { stopSounds(session.bootstrap.station()); continue; }
            boolean paused = minecraft.isPaused();
            if (session.wasPaused && !paused) session.timeline.clear();
            session.wasPaused = paused;
            session.timeline.setPaused(paused);
            long generation = session.timeline.generation();
            if (session.playingGeneration != generation) {
                stopSounds(session.bootstrap.station());
                session.playingGeneration = generation;
            }
            if (paused || !hasVoices(session.bootstrap.station()) || !session.timeline.start(PREBUFFER)) continue;
            for (var voice : VOICES.values()) {
                if (!voice.definition.station().equals(session.bootstrap.station())) continue;
                if (voice.sound != null && voice.sound.isStopped()) voice.stop();
                if (voice.sound != null || now < voice.nextAttempt) continue;
                try {
                    var input = session.timeline.openReader();
                    var definition = voice.definition;
                    voice.sound = SpatialAudio.play(new Vec3(definition.x(), definition.y(), definition.z()), input, definition.volume(), definition.direction());
                    if (session.cancelled || session.timeline.generation() != generation) voice.stop();
                    else if (voice.sound.isStopped()) {
                        voice.stop();
                        voice.nextAttempt = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
                    }
                } catch (IllegalStateException resetDuringStart) {
                    voice.stop();
                }
            }
        }
    }

    public static void stop() {
        VOICES.values().forEach(Voice::stop); VOICES.clear();
        STATIONS.values().forEach(Session::cancel); STATIONS.clear();
        GAME_STATIONS.clear(); debugStation = null;
    }

    public static void stopDebug() {
        stop(DEBUG);
        UUID station = debugStation; debugStation = null;
        if (station != null && !GAME_STATIONS.contains(station)) stopStation(station);
    }

    public static void stop(UUID radio) {
        Voice voice = VOICES.remove(radio);
        if (voice != null) voice.stop();
    }

    /** Emitter definitions remain until their individual stop packets, including during renewal. */
    public static void stopStation(UUID station) {
        Session session = STATIONS.remove(station);
        if (session != null) session.cancel();
        stopSounds(station); GAME_STATIONS.remove(station);
        if (station.equals(debugStation)) debugStation = null;
    }

    public static void gain(RadioGain gain) {
        Voice voice = VOICES.get(gain.radio());
        if (voice == null) return;
        var previous = voice.definition;
        voice.definition = new RadioVoice(previous.radio(), previous.station(), previous.x(), previous.y(), previous.z(), gain.volume(), previous.direction());
        if (voice.sound != null) voice.sound.setRadioVolume(gain.volume());
    }

    private static boolean hasVoices(UUID station) {
        for (var voice : VOICES.values()) if (voice.definition.station().equals(station)) return true;
        return false;
    }

    private static void stopSounds(UUID station) {
        for (var voice : VOICES.values()) if (voice.definition.station().equals(station)) voice.stop();
    }

    private static boolean sameEmitter(RadioVoice first, RadioVoice second) {
        return first.station().equals(second.station()) && first.x() == second.x() && first.y() == second.y()
                && first.z() == second.z() && first.direction() == second.direction();
    }

    private static final class Voice {
        final Object level = Minecraft.getInstance().level;
        final Object player = Minecraft.getInstance().player;
        RadioVoice definition;
        PcmSound sound;
        long nextAttempt;
        Voice(RadioVoice definition) { this.definition = definition; }
        void stop() {
            if (sound != null) { sound.stopPlayback(); sound = null; }
            nextAttempt = 0;
        }
    }

    private static final class Session implements Runnable {
        private final Object level = Minecraft.getInstance().level;
        private final Object player = Minecraft.getInstance().player;
        private final RadioBootstrap bootstrap;
        private final String host;
        private final PcmTimeline timeline = new PcmTimeline(72000);
        private final ArrayBlockingQueue<OpusFrame> incoming = new ArrayBlockingQueue<>(75);
        private volatile boolean cancelled;
        private volatile Future<?> task;
        private long playingGeneration = -1;
        private boolean wasPaused;

        Session(RadioBootstrap bootstrap, String host) { this.bootstrap = bootstrap; this.host = host; }

        private void receive(OpusFrame frame) {
            if (cancelled) return;
            if (!incoming.offer(frame)) { incoming.poll(); incoming.offer(frame); }
        }

        @Override public void run() {
            try (var decoder = new FramePcmDecoder(timeline::offer, timeline::clear);
                 var client = MoqAudioClient.connect(new InetSocketAddress(host, bootstrap.port()),
                         bootstrap.fingerprint(), bootstrap.token(), bootstrap.station(), this::receive)) {
                while (!cancelled && !timeline.isClosed() && client.isConnected()) {
                    OpusFrame frame = incoming.poll(250, TimeUnit.MILLISECONDS);
                    if (frame != null) decoder.accept(frame);
                }
                if (!cancelled && client.failure() != null) reportFailure();
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            } catch (Exception error) {
                if (!cancelled) reportFailure();
            } finally {
                cancelled = true; timeline.close(); incoming.clear();
                Minecraft.getInstance().execute(() -> {
                    if (STATIONS.remove(bootstrap.station(), this)) stopSounds(bootstrap.station());
                });
            }
        }

        private void reportFailure() {
            Minecraft.getInstance().execute(() -> {
                var minecraft = Minecraft.getInstance();
                if (STATIONS.get(bootstrap.station()) == this && minecraft.player == player && minecraft.player != null) {
                    minecraft.player.sendSystemMessage(Component.translatable("spatial_radio.error.station_unavailable"));
                }
            });
        }

        private void cancel() {
            cancelled = true; timeline.close(); incoming.clear();
            Future<?> active = task; if (active != null) active.cancel(true);
        }
    }

    private RadioStreamClient() {}
}
