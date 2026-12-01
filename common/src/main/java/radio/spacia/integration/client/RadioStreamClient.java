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
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;
import radio.spacia.client.audio.PcmSound;
import radio.spacia.client.audio.PcmTimeline;
import radio.spacia.client.audio.SpatialAudio;
import radio.spacia.integration.FramePcmDecoder;
import radio.spacia.media.OpusFrame;
import radio.spacia.protocol.RadioBootstrap;
import radio.spacia.protocol.RadioGain;
import radio.spacia.protocol.RadioVoice;
import radio.spacia.protocol.RadioAudioSettings;
import radio.spacia.protocol.PlaybackStatus;
import radio.spacia.protocol.StationStatus;
import radio.spacia.protocol.StationNowPlaying;
import radio.spacia.client.radio.NowPlaying;
import radio.spacia.client.audio.ClientRadioSettings;
import radio.spacia.radio.SpeakerChannel;
import radio.spacia.protocol.StationPlayback;
import radio.spacia.protocol.StationRetry;
import radio.spacia.transport.MoqAudioClient;

/** One subscription, decoder and playback clock per station, with independent emitter readers. */
public final class RadioStreamClient {
    private static final UUID DEBUG = new UUID(0, 0);
    private static final int PREBUFFER = 24000;
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(17, 17, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32), task -> {
                Thread thread = new Thread(task, "Spatial Radio playback"); thread.setDaemon(true); return thread;
            });
    private static final Map<UUID, Session> STATIONS = new ConcurrentHashMap<>();
    private static final Map<UUID, Voice> VOICES = new HashMap<>();
    private static final Set<UUID> GAME_STATIONS = new HashSet<>();
    private static final Map<UUID, PlaybackStatus> STATUSES = new HashMap<>();
    private static final NowPlaying NOW_PLAYING = new NowPlaying();
    private static int maxStations = 4;
    private static UUID debugStation;
    private static Consumer<CustomPacketPayload> sender;

    public static void initialize(Consumer<CustomPacketPayload> send) { sender = send; }

    public static void accept(RadioAudioSettings settings) {
        ClientRadioSettings.setRange(settings.range());
        maxStations = settings.maxStations();
    }

    public static void accept(StationStatus status) {
        if (Minecraft.getInstance().level != null && hasVoices(status.station())) {
            STATUSES.put(status.station(), status.status());
            if (status.status() == PlaybackStatus.UNAVAILABLE || status.status() == PlaybackStatus.RECONNECTING) NOW_PLAYING.remove(status.station());
        }
    }

    public static void accept(StationNowPlaying metadata) {
        var minecraft = Minecraft.getInstance();
        var session = STATIONS.get(metadata.station());
        if (session == null || session.cancelled || session.level != minecraft.level || session.player != minecraft.player) return;
        session.title = metadata.title();
        if (metadata.title().isEmpty()) NOW_PLAYING.remove(metadata.station());
    }

    public static NowPlaying nowPlaying() { return NOW_PLAYING; }

    public static void tickNowPlaying(boolean itemNameVisible) {
        var minecraft = Minecraft.getInstance();
        NOW_PLAYING.beginTick();
        for (var voice : VOICES.values()) {
            UUID station = voice.definition.station();
            var session = STATIONS.get(station);
            var upstream = STATUSES.get(station);
            if (session == null || session.cancelled || session.level != minecraft.level || session.player != minecraft.player
                    || upstream == PlaybackStatus.UNAVAILABLE || upstream == PlaybackStatus.RECONNECTING
                    || voice.sound == null || !minecraft.getSoundManager().isActive(voice.sound)) continue;
            NOW_PLAYING.hear(station, session.title, voice.sound.audibility());
        }
        NOW_PLAYING.tick((int)(120 * minecraft.options.notificationDisplayTime().get()), itemNameVisible);
    }

    public static PlaybackStatus status(UUID radio, UUID station, boolean powered) {
        if (!powered || station == null) return PlaybackStatus.OFF;
        if (ClientRadioSettings.volume() == 0) return PlaybackStatus.MUTED;
        var voice = VOICES.get(radio);
        if (voice == null) return PlaybackStatus.IDLE;
        var upstream = STATUSES.get(station);
        if (upstream == PlaybackStatus.UNAVAILABLE || upstream == PlaybackStatus.RECONNECTING) return upstream;
        var session = STATIONS.get(station);
        if (session != null && !session.cancelled && session.level == Minecraft.getInstance().level) {
            if (voice != null && voice.sound != null && !voice.sound.isStopped()) return PlaybackStatus.PLAYING;
            return session.status;
        }
        return upstream == null ? PlaybackStatus.IDLE : upstream;
    }

    public static void accept(RadioBootstrap bootstrap) {
        if (!bootstrap.station().equals(debugStation)) stopDebug();
        if (startStation(bootstrap) == null) return;
        debugStation = bootstrap.station();
        accept(new RadioVoice(DEBUG, bootstrap.station(), bootstrap.x(), bootstrap.y(), bootstrap.z(), 100, -1, SpeakerChannel.MONO, 0));
    }

    public static void accept(StationPlayback playback) {
        UUID station = playback.bootstrap().station();
        if (!GAME_STATIONS.contains(station) && GAME_STATIONS.size() >= maxStations) return;
        if (startStation(playback.bootstrap()) != null) GAME_STATIONS.add(station);
    }

    private static Session startStation(RadioBootstrap bootstrap) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.getConnection() == null) return null;
        Session previous = STATIONS.get(bootstrap.station());
        if (previous != null && !previous.cancelled && previous.level == minecraft.level && previous.player == minecraft.player) {
            previous.renew(bootstrap);
            return previous;
        }
        STATIONS.remove(bootstrap.station());
        if (previous != null) previous.cancel();
        stopSounds(bootstrap.station());
        if (STATIONS.size() >= 17) return null;
        String host = bootstrap.host();
        if (host.isEmpty()) {
            var remote = minecraft.getConnection().getConnection().getRemoteAddress();
            host = remote instanceof InetSocketAddress address
                    ? (address.isUnresolved() ? address.getHostString() : address.getAddress().getHostAddress()) : "127.0.0.1";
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
                if (!hasVoices(voice.definition.station())) {
                    STATUSES.remove(voice.definition.station());
                    NOW_PLAYING.remove(voice.definition.station());
                }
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
            if (sender != null && session.retry.retry(now)) sender.accept(new StationRetry(session.bootstrap.station()));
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
                    var definition = voice.definition;
                    var input = session.timeline.openReader(definition.channel());
                    voice.sound = SpatialAudio.play(new Vec3(definition.x(), definition.y(), definition.z()), input, definition.volume(), definition.direction(), definition.tilt());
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
        STATUSES.clear(); NOW_PLAYING.clear(); maxStations = 4; ClientRadioSettings.resetRange();
    }

    public static void stopDebug() {
        stop(DEBUG);
        UUID station = debugStation; debugStation = null;
        if (station != null && !GAME_STATIONS.contains(station)) stopStation(station);
    }

    public static void stop(UUID radio) {
        Voice voice = VOICES.remove(radio);
        if (voice != null) voice.stop();
        if (voice != null && !hasVoices(voice.definition.station())) {
            STATUSES.remove(voice.definition.station());
            NOW_PLAYING.remove(voice.definition.station());
        }
    }

    /** Emitter definitions remain until their individual stop packets, including during renewal. */
    public static void stopStation(UUID station) {
        Session session = STATIONS.remove(station);
        if (session != null) session.cancel();
        stopSounds(station); GAME_STATIONS.remove(station);
        STATUSES.remove(station);
        if (station.equals(debugStation)) debugStation = null;
    }

    public static void gain(RadioGain gain) {
        Voice voice = VOICES.get(gain.radio());
        if (voice == null) return;
        var previous = voice.definition;
        voice.definition = new RadioVoice(previous.radio(), previous.station(), previous.x(), previous.y(), previous.z(), gain.volume(), previous.direction(), previous.channel(), previous.tilt());
        if (voice.sound != null) voice.sound.setRadioVolume(gain.volume());
    }

    private static boolean hasVoices(UUID station) {
        for (var voice : VOICES.values()) if (voice.definition.station().equals(station)) return true;
        return false;
    }

    private static void stopSounds(UUID station) {
        NOW_PLAYING.remove(station);
        for (var voice : VOICES.values()) if (voice.definition.station().equals(station)) voice.stop();
    }

    private static boolean sameEmitter(RadioVoice first, RadioVoice second) {
        return first.station().equals(second.station()) && first.x() == second.x() && first.y() == second.y()
                && first.z() == second.z() && first.direction() == second.direction() && first.channel() == second.channel() && first.tilt() == second.tilt();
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
        private final PlaybackRetry retry = new PlaybackRetry();
        private final ArrayBlockingQueue<Attempt> renewals = new ArrayBlockingQueue<>(1);
        private volatile long revision;
        private boolean failureReported;
        private PlaybackStatus status = PlaybackStatus.CONNECTING;
        private String title = "";
        private final PcmTimeline timeline = new PcmTimeline(72000);
        private final ArrayBlockingQueue<OpusFrame> incoming = new ArrayBlockingQueue<>(75);
        private volatile boolean cancelled;
        private volatile Future<?> task;
        private long playingGeneration = -1;
        private boolean wasPaused;

        Session(RadioBootstrap bootstrap, String host) {
            this.bootstrap = bootstrap; this.host = host;
            renew(bootstrap);
        }

        private synchronized void renew(RadioBootstrap fresh) {
            retry.connecting();
            status = failureReported ? PlaybackStatus.RECONNECTING : PlaybackStatus.CONNECTING;
            long version = ++revision;
            renewals.clear();
            renewals.offer(new Attempt(fresh, version));
        }

        private synchronized void receive(OpusFrame frame, long version) {
            if (cancelled || revision != version) return;
            if (!incoming.offer(frame)) { incoming.poll(); incoming.offer(frame); }
        }

        @Override public void run() {
            try {
                while (!cancelled && !timeline.isClosed()) {
                    Attempt attempt = renewals.take();
                    incoming.clear(); timeline.clear();
                    boolean receivedAudio = false;
                    try (var decoder = new FramePcmDecoder(timeline);
                         var client = MoqAudioClient.connect(new InetSocketAddress(attempt.bootstrap().host().isEmpty() ? host : attempt.bootstrap().host(), attempt.bootstrap().port()),
                                 attempt.bootstrap().fingerprint(), attempt.bootstrap().token(), bootstrap.station(),
                                 frame -> receive(frame, attempt.revision()))) {
                        Minecraft.getInstance().execute(() -> {
                            if (current(attempt.revision())) status = PlaybackStatus.BUFFERING;
                        });
                        while (!cancelled && revision == attempt.revision() && client.isConnected()) {
                            OpusFrame frame = incoming.poll(250, TimeUnit.MILLISECONDS);
                            if (frame != null && revision == attempt.revision() && decoder.accept(frame) && !receivedAudio) {
                                receivedAudio = true;
                                Minecraft.getInstance().execute(() -> {
                                    if (current(attempt.revision())) { retry.succeeded(); failureReported = false; }
                                });
                            }
                        }
                    } catch (InterruptedException error) {
                        throw error;
                    } catch (Exception error) {
                        // The game connection supplies a fresh single-use capability before another attempt.
                    }
                    if (!cancelled && revision == attempt.revision()) {
                        incoming.clear(); timeline.clear();
                        Minecraft.getInstance().execute(() -> failed(attempt.revision()));
                    }
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            } finally {
                cancelled = true; timeline.close(); incoming.clear(); renewals.clear();
                Minecraft.getInstance().execute(() -> {
                    if (STATIONS.remove(bootstrap.station(), this)) stopSounds(bootstrap.station());
                });
            }
        }

        private boolean current(long version) {
            var minecraft = Minecraft.getInstance();
            return !cancelled && revision == version && STATIONS.get(bootstrap.station()) == this
                    && minecraft.level == level && minecraft.player == player;
        }

        private void failed(long version) {
            if (!current(version)) return;
            retry.failed(System.nanoTime());
            status = PlaybackStatus.RECONNECTING;
            stopSounds(bootstrap.station());
            if (!failureReported && Minecraft.getInstance().player != null) {
                failureReported = true;
                Minecraft.getInstance().player.sendSystemMessage(Component.translatable("spatial_radio.error.station_unavailable"));
            }
        }

        private record Attempt(RadioBootstrap bootstrap, long revision) {}

        private void cancel() {
            cancelled = true; timeline.close(); incoming.clear(); renewals.clear();
            Future<?> active = task; if (active != null) active.cancel(true);
        }
    }

    private RadioStreamClient() {}
}
