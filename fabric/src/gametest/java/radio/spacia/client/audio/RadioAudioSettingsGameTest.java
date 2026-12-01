package radio.spacia.client.audio;

import radio.spacia.GameTestNetwork;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.options.SoundOptionsScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Personal volume changes existing native channels without touching speaker or category volume. */
public final class RadioAudioSettingsGameTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        int originalVolume = ClientRadioSettings.volume();
        try (var world = context.worldBuilder().create()) {
            world.getServer().runCommand("fill -3 100 -3 8 105 3 minecraft:air");
            world.getServer().runCommand("fill -3 100 -3 8 100 3 minecraft:stone");
            world.getServer().runCommand("gamemode spectator @p");
            world.getServer().runCommand("tp @p 5.5 101 0.5 90 0");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitTicks(10);
            try (var pcm = new PcmBuffer(72000); var worker = Executors.newSingleThreadScheduledExecutor()) {
                var producer = new TestTone(pcm);
                producer.future = worker.scheduleAtFixedRate(producer, 0, 20, TimeUnit.MILLISECONDS);
                PcmSound sound = context.computeOnClient(client -> {
                    ClientRadioSettings.setVolume(100);
                    ClientRadioSettings.setRange(48);
                    client.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.2);
                    client.options.getSoundSourceOptionInstance(SoundSource.BLOCKS).set(1.0);
                    return SpatialAudio.play(new Vec3(0.5, 102.6, 0.5), pcm, 80);
                });
                try {
                    context.waitFor(client -> sound.audibility() > 0.1f && client.getSoundManager().isActive(sound));
                    float full = context.computeOnClient(client -> sound.audibility());
                    context.runOnClient(client -> ClientRadioSettings.setVolume(25));
                    context.waitFor(client -> Math.abs(sound.audibility() - full * 0.25f) < 0.001f);
                    context.runOnClient(client -> ClientRadioSettings.setRange(4));
                    context.waitFor(client -> sound.audibility() == 0 && SpatialAudio.musicGain() == 1);
                    context.runOnClient(client -> ClientRadioSettings.setRange(48));
                    context.waitFor(client -> sound.audibility() > 0);
                    context.runOnClient(client -> client.setScreen(new SoundOptionsScreen(null, client.options)));
                    context.waitForScreen(SoundOptionsScreen.class);
                    context.waitTicks(2);
                    context.runOnClient(client -> setSlider(findRadioSlider(client.screen), 0));
                    context.waitFor(client -> ClientRadioSettings.volume() == 0);
                    context.runOnClient(client -> client.screen.onClose());
                    context.waitFor(client -> sound.audibility() == 0 && SpatialAudio.musicGain() == 1);
                    context.runOnClient(client -> {
                        check(client.getSoundManager().isActive(sound) && !sound.isStopped() && !pcm.isClosed(), "Personal mute stopped the station reader");
                        check(client.options.getSoundSourceOptionInstance(SoundSource.BLOCKS).get() == 1.0, "Personal volume changed block sounds");
                        ClientRadioSettings.initialize(client.gameDirectory.toPath().resolve("config/spatial_radio-client.json"));
                        check(ClientRadioSettings.volume() == 0, "Sound settings did not persist the personal radio volume");
                        client.setScreen(new SoundOptionsScreen(null, client.options));
                    });
                    context.waitTicks(2);
                    context.runOnClient(client -> {
                        setSlider(findRadioSlider(client.screen), 1);
                    });
                    context.waitFor(client -> ClientRadioSettings.volume() == 100);
                    context.takeScreenshot("radio-sound-settings");
                    context.runOnClient(client -> client.screen.onClose());
                    context.waitFor(client -> client.screen == null && Math.abs(sound.audibility() - full) < 0.001f);
                    context.runOnClient(client -> {
                        check(client.getSoundManager().isActive(sound), "Settings screen restarted the radio channel");
                        check(client.options.getSoundSourceOptionInstance(SoundSource.MASTER).get() == 0.2, "Personal volume changed master sound volume");
                    });
                    context.runOnClient(client -> ClientRadioSettings.setVolume(0));
                    try (var mutedPcm = new PcmBuffer(72000)) {
                        PcmSound muted = context.computeOnClient(client -> SpatialAudio.play(new Vec3(0.5, 102.6, 0.5), mutedPcm));
                        try {
                            context.waitFor(client -> client.getSoundManager().isActive(muted) && muted.audibility() == 0);
                            context.runOnClient(client -> ClientRadioSettings.setVolume(100));
                            context.waitFor(client -> muted.audibility() > 0 && client.getSoundManager().isActive(sound));
                        } finally { context.runOnClient(client -> muted.stopPlayback()); }
                    }
                } finally {
                    context.runOnClient(client -> sound.stopPlayback());
                    worker.shutdownNow();
                }
            }
        } finally {
            context.runOnClient(client -> { ClientRadioSettings.setVolume(originalVolume); ClientRadioSettings.resetRange(); });
        }
        context.waitFor(client -> SpatialAudio.musicGain() == 1);
        radio.spacia.GameTestCompletion.passed(getClass());
    }

    private static AbstractSliderButton findRadioSlider(GuiEventListener widget) {
        if (widget instanceof AbstractSliderButton slider && slider.getMessage().getString()
                .startsWith(Component.translatable("spatial_radio.radio_volume").getString() + ":")) return slider;
        if (widget instanceof ContainerEventHandler container) for (var child : container.children()) {
            var found = findRadioSlider(child);
            if (found != null) return found;
        }
        return null;
    }

    private static void setSlider(AbstractSliderButton slider, double value) {
        check(slider != null, "Sound settings did not expose the personal Radio slider");
        var mouse = new MouseButtonEvent(slider.getX() + 4 + value * (slider.getWidth() - 8),
                slider.getY() + slider.getHeight() / 2.0, new MouseButtonInfo(0, 0));
        slider.onClick(mouse, false);
        slider.onRelease(mouse);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
