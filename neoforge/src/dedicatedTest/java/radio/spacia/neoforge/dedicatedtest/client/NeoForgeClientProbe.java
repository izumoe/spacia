package radio.spacia.neoforge.dedicatedtest.client;

import com.google.gson.JsonObject;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import radio.spacia.client.audio.ClientRadioSettings;
import radio.spacia.client.audio.PcmSound;
import radio.spacia.client.audio.SpatialAudio;
import radio.spacia.integration.client.RadioStreamClient;

/** Observe packaged NeoForge playback without a second radio-control protocol. */
@EventBusSubscriber(modid = "spatial_radio_neoforge_test", value = Dist.CLIENT)
public final class NeoForgeClientProbe {
    private static final String configured = System.getProperty("spatialradio.test.directory");
    private static final Path directory = configured == null ? null : Path.of(configured);
    private static final AtomicLong nonsilentReads = new AtomicLong();
    private static final ArrayList<PcmSound> sounds = new ArrayList<>();
    private static int ticks;
    private static boolean listening;
    private static String modSource;

    public static void recordPcm(ByteBuffer pcm) {
        if (directory == null || pcm == null) return;
        var data = pcm.duplicate().order(ByteOrder.nativeOrder());
        while (data.remaining() >= 2) if (Math.abs((int)data.getShort()) > 32) {
            nonsilentReads.incrementAndGet();
            break;
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (directory == null || ++ticks % 5 != 0) return;
        var client = Minecraft.getInstance();
        try {
            if (Files.exists(directory.resolve("stop"))) { client.stop(); return; }
            if (!listening) {
                client.getSoundManager().addListener((sound, soundEvent, range) -> {
                    if (sound instanceof PcmSound pcm) sounds.add(pcm);
                });
                client.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.2);
                client.options.getSoundSourceOptionInstance(SoundSource.BLOCKS).set(1.0);
                ClientRadioSettings.setVolume(100);
                modSource = ModList.get().getModContainerById("spatial_radio").orElseThrow().getModInfo()
                        .getOwningFile().getFile().getFilePath().toString();
                listening = true;
            }
            sounds.removeIf(PcmSound::isStopped);
            var status = new JsonObject();
            status.addProperty("connected", client.level != null && client.player != null);
            status.addProperty("arenaLoaded", client.level != null && client.level.isLoaded(new BlockPos(-4, 100, -4))
                    && client.level.isLoaded(new BlockPos(10, 108, 10)));
            status.addProperty("integratedServer", client.getSingleplayerServer() != null);
            status.addProperty("activeVoices", sounds.stream().filter(client.getSoundManager()::isActive).count());
            status.addProperty("nonsilentReads", nonsilentReads.get());
            status.addProperty("musicGain", SpatialAudio.musicGain());
            status.addProperty("radioRange", ClientRadioSettings.range());
            status.addProperty("nowPlaying", RadioStreamClient.nowPlaying().title());
            status.addProperty("modSource", modSource);
            if (client.screen instanceof DisconnectedScreen screen) status.addProperty("error", screen.getNarrationMessage().getString());
            var temporary = directory.resolve("status.tmp");
            Files.writeString(temporary, status.toString());
            Files.move(temporary, directory.resolve("status.json"), StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception failure) {
            throw new IllegalStateException("Cannot record NeoForge client smoke status", failure);
        }
    }

    private NeoForgeClientProbe() {}
}
