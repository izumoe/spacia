package radio.spacia.client.audio;

import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

public final class SpatialAudio {
    private static final java.util.concurrent.ScheduledExecutorService TONE_WORKER = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "Spatial Radio test tone");
        thread.setDaemon(true);
        return thread;
    });
    private static PcmSound testTone;
    private static final ArrayList<PcmSound> SOURCES = new ArrayList<>();
    private static final MusicDucking MUSIC = new MusicDucking();

    /** Called on the client thread; PCM production belongs on a worker. */
    public static PcmSound play(Vec3 position, PcmBuffer buffer) {
        return play(position, buffer, 100);
    }

    public static PcmSound play(Vec3 position, PcmBuffer buffer, int volume) {
        return play(position, buffer, volume, -1, 0);
    }

    public static PcmSound play(Vec3 position, PcmInput input, int volume, int direction, int tilt) {
        PcmSound sound = new PcmSound(position, CompletableFuture.completedFuture(new PcmAudioStream(input)), direction, tilt);
        sound.setRadioVolume(volume);
        if (Minecraft.getInstance().getSoundManager().play(sound) == net.minecraft.client.sounds.SoundEngine.PlayResult.NOT_STARTED) {
            sound.stopPlayback();
        } else {
            SOURCES.add(sound);
        }
        return sound;
    }

    public static float musicGain() { return MUSIC.gain(); }

    /** Called on each client tick so existing and newly started music share the same gain. */
    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        var manager = minecraft.getSoundManager();
        float previous = MUSIC.gain();
        float loudest = 0;
        for (int i = SOURCES.size() - 1; i >= 0; i--) {
            PcmSound sound = SOURCES.get(i);
            if (minecraft.level == null || sound.isStopped() || !manager.isActive(sound)) {
                sound.stopPlayback();
                SOURCES.remove(i);
            } else {
                loudest = Math.max(loudest, sound.audibility());
            }
        }
        if (minecraft.level == null) MUSIC.reset();
        else MUSIC.tick(minecraft.isPaused() ? 0 : loudest);
        if (MUSIC.gain() != previous) manager.refreshCategoryVolume(SoundSource.MUSIC);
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
