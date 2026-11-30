package radio.spacia.integration.client;

import java.net.InetSocketAddress;
import java.util.concurrent.ArrayBlockingQueue;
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
import radio.spacia.transport.MoqAudioClient;

/** One development stream, decoded off the client and audio threads. */
public final class RadioStreamClient {
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), task -> {
                Thread thread = new Thread(task, "Spatial Radio playback"); thread.setDaemon(true); return thread;
            });
    private static volatile Session current;

    public static void accept(RadioBootstrap bootstrap) {
        stop();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.getConnection() == null) return;
        String host = bootstrap.host();
        if (host.isEmpty()) {
            var remote = minecraft.getConnection().getConnection().getRemoteAddress();
            host = remote instanceof InetSocketAddress address ? address.getHostString() : "127.0.0.1";
        }
        Session session = new Session(bootstrap, host);
        current = session;
        WORKER.purge();
        try { session.task = WORKER.submit(session); }
        catch (java.util.concurrent.RejectedExecutionException error) {
            session.cancel(); current = null;
            if (minecraft.player != null) minecraft.player.sendSystemMessage(Component.literal("Radio is still closing its previous connection; try again shortly."));
        }
    }

    public static void tick() {
        Session session = current;
        Minecraft minecraft = Minecraft.getInstance();
        if (session != null && (minecraft.level != session.level || minecraft.player != session.player)) stop();
    }

    public static void stop() {
        Session session = current; current = null;
        if (session != null) session.cancel();
    }

    private static final class Session implements Runnable {
        private final Object level = Minecraft.getInstance().level;
        private final Object player = Minecraft.getInstance().player;
        private final RadioBootstrap bootstrap;
        private final String host;
        private final PcmBuffer pcm = new PcmBuffer(72000);
        private final ArrayBlockingQueue<OpusFrame> incoming = new ArrayBlockingQueue<>(75);
        private volatile boolean cancelled;
        private volatile Future<?> task;
        private volatile PcmSound sound;
        private boolean playQueued;

        Session(RadioBootstrap bootstrap, String host) { this.bootstrap = bootstrap; this.host = host; }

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
                            if (current == this && !cancelled) sound = SpatialAudio.play(new Vec3(bootstrap.x(), bootstrap.y(), bootstrap.z()), pcm);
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
                PcmSound active = sound;
                if (active != null) active.stopPlayback();
            }
        }

        private void reportFailure() {
            Minecraft.getInstance().execute(() -> {
                var minecraft = Minecraft.getInstance();
                if (current == this && minecraft.player != null) {
                    minecraft.player.sendSystemMessage(Component.literal("Radio connection ended. Check the server's UDP port and start the stream again."));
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
