package radio.spacia.client.audio;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

public final class SpatialAudio {
    private static final java.util.concurrent.ScheduledExecutorService TONE_WORKER = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "Spatial Radio test tone");
        thread.setDaemon(true);
        return thread;
    });
    private static PcmSound testTone;

    /** Called on the client thread; PCM production belongs on a worker. */
    public static PcmSound play(Vec3 position, PcmBuffer buffer) {
        PcmSound sound = new PcmSound(position, CompletableFuture.completedFuture(new PcmAudioStream(buffer)));
        if (Minecraft.getInstance().getSoundManager().play(sound) == net.minecraft.client.sounds.SoundEngine.PlayResult.NOT_STARTED) {
            sound.stopPlayback();
        }
        return sound;
    }

    public static void startTestTone(Vec3 position) {
        stopTestTone();
        PcmBuffer buffer = new PcmBuffer(72000);
        testTone = play(position, buffer);
        TestTone producer = new TestTone(buffer);
        producer.future = TONE_WORKER.scheduleAtFixedRate(producer, 0, 20, TimeUnit.MILLISECONDS);
    }

    public static void stopTestTone() {
        if (testTone != null) {
            testTone.stopPlayback();
            testTone = null;
        }
    }

    private SpatialAudio() {}
}
