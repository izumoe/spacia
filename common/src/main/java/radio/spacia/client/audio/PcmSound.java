package radio.spacia.client.audio;

import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.minecraft.world.phys.Vec3;

/** A stationary source whose PCM stream shares Minecraft's channel lifecycle. */
public final class PcmSound extends AbstractSoundInstance implements TickableSoundInstance {
    private static final float BASE_VOLUME = 0.5f;
    static final Identifier ID = Identifier.fromNamespaceAndPath("spatial_radio", "pcm");
    private final Object level;
    private final Vec3 position;
    private final int direction;
    private final int tilt;
    private final CompletableFuture<AudioStream> stream;
    private final WeighedSoundEvents soundEvent;
    private volatile boolean stopped;
    private float radioVolume = 1;
    private int occlusionTicks;
    private Occlusion occlusion = Occlusion.CLEAR;

    PcmSound(Vec3 position, CompletableFuture<AudioStream> stream, int direction, int tilt) {
        super(ID, SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
        if (direction < -1 || direction > 15 || tilt < -2 || tilt > 2) throw new IllegalArgumentException("Invalid speaker direction");
        this.level = Minecraft.getInstance().level;
        this.position = position;
        this.direction = direction;
        this.tilt = tilt;
        this.stream = stream;
        this.x = position.x;
        this.y = position.y;
        this.z = position.z;
        this.attenuation = Attenuation.NONE;
        this.sound = new Sound(ID, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE, true, false, ClientRadioSettings.range());
        this.soundEvent = new WeighedSoundEvents(ID, null);
        this.soundEvent.addSound(this.sound);
        stream.thenAccept(audio -> {
            if (stopped) close(audio);
        });
        tick();
    }

    @Override
    public WeighedSoundEvents resolve(SoundManager manager) {
        return soundEvent;
    }

    // Loader sound extensions dispatch these methods from their vanilla stream hook.
    public CompletableFuture<AudioStream> getStream(net.minecraft.client.sounds.SoundBufferLibrary library, Sound sound, boolean looping) {
        return stream;
    }

    public CompletableFuture<AudioStream> getAudioStream(net.minecraft.client.sounds.SoundBufferLibrary library, Identifier path, boolean looping) {
        return stream;
    }

    @Override
    public void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.level != level) {
            stopPlayback();
            return;
        }
        Vec3 listener = minecraft.gameRenderer.getMainCamera().position();
        double dx = listener.x - position.x, dy = listener.y - position.y, dz = listener.z - position.z;
        volume = DistanceAttenuation.gain(Math.sqrt(dx * dx + dy * dy + dz * dz), ClientRadioSettings.range())
                * BASE_VOLUME * radioVolume * (ClientRadioSettings.volume() / 100f)
                * SpeakerDirectivity.gain(direction, tilt, dx, dy, dz);
        if (--occlusionTicks <= 0) {
            occlusionTicks = 5;
            occlusion = BlockOcclusion.sample(minecraft.level, position, listener, SoundPhysicsBridge.active());
            if (stream.getNow(null) instanceof PcmAudioStream pcm) pcm.setOcclusion(occlusion);
        }
    }

    public void setRadioVolume(int percent) {
        if (percent < 0 || percent > 100) throw new IllegalArgumentException("Invalid radio volume");
        radioVolume = percent / 100f;
        tick();
    }

    public float audibility() {
        Minecraft minecraft = Minecraft.getInstance();
        if (isStopped() || minecraft.level != level) return 0;
        return Math.min(1, volume / BASE_VOLUME * occlusion.gain() * minecraft.options.getFinalSoundSourceVolume(SoundSource.BLOCKS));
    }

    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public boolean isStopped() {
        return stopped || stream.isDone() && stream.getNow(null) instanceof PcmAudioStream pcm && pcm.isClosed();
    }

    public void stopPlayback() {
        if (stopped) return;
        stopped = true;
        stream.thenAccept(PcmSound::close);
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> minecraft.getSoundManager().stop(this));
    }

    private static void close(AudioStream audio) {
        try {
            audio.close();
        } catch (java.io.IOException exception) {
            org.slf4j.LoggerFactory.getLogger("Spatial Radio").warn("Failed to close PCM audio", exception);
        }
    }
}
