package radio.spacia.integration.client;

import java.net.InetSocketAddress;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import radio.spacia.client.audio.PcmBuffer;
import radio.spacia.client.audio.PcmSound;
import radio.spacia.client.audio.SpatialAudio;
import radio.spacia.integration.FramePcmDecoder;
import radio.spacia.media.OpusFrame;
import radio.spacia.protocol.RadioBootstrap;
import radio.spacia.protocol.RadioGain;
import radio.spacia.protocol.RadioVoice;
import radio.spacia.transport.MoqAudioClient;

/** Bounded radio voices, decoded off the client and audio threads. */
public final class RadioStreamClient {
    private static final UUID DEBUG = new UUID(0, 0);
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(5, 5, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8), task -> {
                Thread thread = new Thread(task, "Spatial Radio playback"); thread.setDaemon(true); return thread;
            });
    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();

    public static void accept(RadioBootstrap bootstrap) {
        accept(DEBUG, bootstrap, 100);
    }

    public static void accept(RadioVoice voice) {
        accept(voice.radio(), voice.bootstrap(), voice.volume());
    }

    private static void accept(UUID radio, RadioBootstrap bootstrap, int volume) {
        stop(radio);
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.getConnection() == null) return;
        if (SESSIONS.size() >= 5) return;
        String host = bootstrap.host();
        if (host.isEmpty()) {
            var remote = minecraft.getConnection().getConnection().getRemoteAddress();
            host = remote instanceof InetSocketAddress address ? address.getHostString() : "127.0.0.1";
        }
        Session session = new Session(radio, bootstrap, host, volume);
        SESSIONS.put(radio, session);
        WORKER.purge();
        try { session.task = WORKER.submit(session); }
        catch (java.util.concurrent.RejectedExecutionException error) {
            session.cancel(); SESSIONS.remove(radio, session);
            if (minecraft.player != null) minecraft.player.sendSystemMessage(Component.translatable("spatial_radio.error.station_unavailable"));
        }
    }

    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        for (var entry : SESSIONS.entrySet()) {
            Session session = entry.getValue();
            if (minecraft.level != session.level || minecraft.player != session.player) stop(entry.getKey());
        }
    }

    public static void stop() {
        for (UUID radio : SESSIONS.keySet()) stop(radio);
    }

    public static void stopDebug() { stop(DEBUG); }

    public static void stop(UUID radio) {
        Session session = SESSIONS.remove(radio);
        if (session != null) session.cancel();
    }

    public static void gain(RadioGain gain) {
        Session session = SESSIONS.get(gain.radio());
        if (session == null) return;
        session.volume = gain.volume();
        if (session.sound != null) session.sound.setRadioVolume(gain.volume());
    }

    private static final class Session implements Runnable {
        private final Object level = Minecraft.getInstance().level;
        private final Object player = Minecraft.getInstance().player;
        private final RadioBootstrap bootstrap;
        private final UUID radio;
        private final String host;
        private final PcmBuffer pcm = new PcmBuffer(72000);
        private final ArrayBlockingQueue<OpusFrame> incoming = new ArrayBlockingQueue<>(75);
        private volatile boolean cancelled;
        private volatile Future<?> task;
        private volatile PcmSound sound;
        private volatile int volume;
        private boolean playQueued;

        Session(UUID radio, RadioBootstrap bootstrap, String host, int volume) {
            this.radio = radio; this.bootstrap = bootstrap; this.host = host; this.volume = volume;
        }

        private void receive(OpusFrame frame) {
            if (cancelled) return;
            if (!incoming.offer(frame)) { incoming.poll(); incoming.offer(frame); }
        }

        @Override public void run() {
            try (var decoder = new FramePcmDecoder(pcm);
                 var client = MoqAudioClient.connect(new InetSocketAddress(host, bootstrap.port()),
                         bootstrap.fingerprint(), bootstrap.token(), bootstrap.station(), this::receive)) {
                while (!cancelled && !pcm.isClosed() && client.isConnected()) {
                    OpusFrame frame = incoming.poll(250, TimeUnit.MILLISECONDS);
                    if (frame == null) continue;
                    decoder.accept(frame);
                    if (!playQueued && pcm.queuedSamples() >= 19200) {
                        playQueued = true;
                        Minecraft.getInstance().execute(() -> {
                            if (SESSIONS.get(radio) == this && !cancelled) {
                                sound = SpatialAudio.play(new Vec3(bootstrap.x(), bootstrap.y(), bootstrap.z()), pcm, volume);
                                if (cancelled || pcm.isClosed() || SESSIONS.get(radio) != this) sound.stopPlayback();
                            }
                        });
                    }
                }
                if (!cancelled && client.failure() != null) reportFailure();
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            } catch (Exception error) {
                if (!cancelled) reportFailure();
            } finally {
                cancelled = true; pcm.close(); incoming.clear();
                Minecraft.getInstance().execute(() -> SESSIONS.remove(radio, this));
                PcmSound active = sound;
                if (active != null) active.stopPlayback();
            }
        }

        private void reportFailure() {
            Minecraft.getInstance().execute(() -> {
                var minecraft = Minecraft.getInstance();
                if (SESSIONS.get(radio) == this && minecraft.player != null) {
                    minecraft.player.sendSystemMessage(Component.translatable("spatial_radio.error.station_unavailable"));
                }
            });
        }

        private void cancel() {
            cancelled = true; pcm.close(); incoming.clear();
            Future<?> active = task; if (active != null) active.cancel(true);
            PcmSound playing = sound; if (playing != null) playing.stopPlayback();
        }
    }

    private RadioStreamClient() {}
}
