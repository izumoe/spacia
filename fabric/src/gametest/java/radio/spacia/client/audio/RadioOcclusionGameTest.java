package radio.spacia.client.audio;

import radio.spacia.GameTestNetwork;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Exercises the real world observer and Minecraft sound-channel lifecycle. */
public final class RadioOcclusionGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            world.getServer().runCommand("fill -3 100 -3 8 105 3 minecraft:air");
            world.getServer().runCommand("fill -3 100 -3 8 100 3 minecraft:stone");
            world.getServer().runCommand("gamemode creative @p");
            world.getServer().runCommand("tp @p 5.5 101 0.5 90 0");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitTicks(10);
            try (var pcm = new PcmBuffer(72000); var worker = Executors.newSingleThreadScheduledExecutor()) {
                var producer = new TestTone(pcm);
                producer.future = worker.scheduleAtFixedRate(producer, 0, 20, TimeUnit.MILLISECONDS);
                PcmSound sound = context.computeOnClient(client -> {
                    client.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.2);
                    client.options.getSoundSourceOptionInstance(SoundSource.BLOCKS).set(1.0);
                    return SpatialAudio.play(new Vec3(0.5, 102.6, 0.5), pcm);
                });
                try {
                    context.waitFor(client -> sound.audibility() > 0.1f && client.getSoundManager().isActive(sound));
                    float clearGain = context.computeOnClient(client -> sound.audibility());
                    context.runOnClient(client -> sound.setRadioVolume(0));
                    context.waitFor(client -> sound.audibility() == 0 && SpatialAudio.musicGain() == 1);
                    context.runOnClient(client -> sound.setRadioVolume(25));
                    context.waitFor(client -> Math.abs(sound.audibility() - clearGain * 0.25f) < 0.01f);
                    context.runOnClient(client -> sound.setRadioVolume(100));
                    context.waitFor(client -> sound.audibility() > clearGain * 0.9f);
                    boolean external = context.computeOnClient(client -> SoundPhysicsBridge.active());
                    if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("sound_physics_remastered") && !external) {
                        throw new AssertionError("Sound Physics bridge did not activate");
                    }
                    world.getServer().runCommand("fill 2 101 -2 2 105 2 minecraft:white_wool");
                    GameTestNetwork.waitForClientboundPackets(context, world.getServer());
                    context.waitFor(client -> sound.audibility() == 0);
                    context.waitFor(client -> SpatialAudio.musicGain() == 1);
                    context.takeScreenshot("radio-wool-barrier");
                    world.getServer().runCommand("fill 2 101 -2 2 105 2 minecraft:stone");
                    GameTestNetwork.waitForClientboundPackets(context, world.getServer());
                    if (external) context.waitFor(client -> sound.audibility() > clearGain * 0.9f);
                    else context.waitFor(client -> sound.audibility() > clearGain * 0.2f && sound.audibility() < clearGain * 0.4f);
                    world.getServer().runCommand("fill 2 101 -2 2 105 2 minecraft:air");
                    GameTestNetwork.waitForClientboundPackets(context, world.getServer());
                    context.waitFor(client -> sound.audibility() > clearGain * 0.9f);
                    context.runOnClient(client -> pcm.close());
                    context.waitFor(client -> sound.isStopped() && !client.getSoundManager().isActive(sound) && SpatialAudio.musicGain() == 1);
                } finally {
                    context.runOnClient(client -> sound.stopPlayback());
                    worker.shutdownNow();
                }
                context.waitFor(client -> sound.isStopped());
            }
            context.waitFor(client -> SpatialAudio.musicGain() == 1);
            if ("true".equals(System.getenv("SPATIAL_RADIO_LIVE_SMOKE"))) {
                world.getServer().runCommand("execute as @p run spatialradio stream https://icecast.radiofrance.fr/fip-midfi.mp3");
                try {
                    context.waitFor(client -> SpatialAudio.musicGain() < 0.99f, 600);
                    world.getServer().runCommand("tp @p 0.5 101 0.5 -90 0");
                    world.getServer().runCommand("fill 2 101 -2 2 105 2 minecraft:white_wool");
                    GameTestNetwork.waitForClientboundPackets(context, world.getServer());
                    context.waitFor(client -> SpatialAudio.musicGain() == 1);
                    world.getServer().runCommand("fill 2 101 -2 2 105 2 minecraft:air");
                    GameTestNetwork.waitForClientboundPackets(context, world.getServer());
                    context.waitFor(client -> SpatialAudio.musicGain() < 0.99f);
                } finally {
                    world.getServer().runCommand("execute as @p run spatialradio streamstop");
                }
                context.waitFor(client -> SpatialAudio.musicGain() == 1);
            }
        }
        context.waitFor(client -> SpatialAudio.musicGain() == 1);
        radio.spacia.GameTestCompletion.passed(getClass());
    }
}
