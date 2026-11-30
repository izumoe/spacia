package radio.spacia.client.audio;

import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Real sound channels share one station timeline but retain their own directional gain. */
public final class SpeakerAudioGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            world.getServer().runCommand("fill -8 100 -3 8 104 3 minecraft:air");
            world.getServer().runCommand("fill -8 100 -3 8 100 3 minecraft:stone");
            world.getServer().runCommand("gamemode creative @p");
            world.getServer().runCommand("tp @p 5.5 101 0.5 90 0");
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(10);
            try (var timeline = new PcmTimeline(72000); var worker = Executors.newSingleThreadScheduledExecutor()) {
                short[] tone = new short[960];
                for (int i = 0; i < tone.length; i++) tone[i] = (short)(6000 * Math.sin(2 * Math.PI * 400 * i / 48000));
                long[] time = {0};
                worker.scheduleAtFixedRate(() -> { timeline.offer(tone, time[0]); time[0] += tone.length; }, 0, 20, TimeUnit.MILLISECONDS);
                context.waitFor(client -> timeline.bufferedSamples() >= 24000);
                PcmSound[] sounds = context.computeOnClient(client -> {
                    client.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.2);
                    client.options.getSoundSourceOptionInstance(SoundSource.BLOCKS).set(1.0);
                    if (!timeline.start(24000)) throw new AssertionError("Station did not prebuffer");
                    var position = new Vec3(0.5, 102.6, 0.5);
                    return new PcmSound[]{SpatialAudio.play(position, timeline.openReader(), 100, 4),
                            SpatialAudio.play(position, timeline.openReader(), 100, -1)};
                });
                try {
                    context.waitFor(client -> client.getSoundManager().isActive(sounds[0]) && client.getSoundManager().isActive(sounds[1]));
                    context.waitFor(client -> sounds[0].audibility() > 0.1f && Math.abs(sounds[0].audibility() - sounds[1].audibility()) < 0.01f);
                    world.getServer().runCommand("tp @p -4.5 101 0.5 -90 0");
                    world.getConnection().waitForClientboundPackets();
                    context.waitFor(client -> sounds[0].audibility() > 0 && Math.abs(sounds[0].audibility() / sounds[1].audibility() - 0.15f) < 0.01f);
                    context.runOnClient(client -> sounds[0].stopPlayback());
                    context.waitFor(client -> sounds[0].isStopped() && client.getSoundManager().isActive(sounds[1]) && !timeline.isClosed());
                    context.runOnClient(client -> timeline.clear());
                    context.waitFor(client -> sounds[1].isStopped() && SpatialAudio.musicGain() == 1);
                    context.waitFor(client -> !client.getSoundManager().isActive(sounds[0]) && !client.getSoundManager().isActive(sounds[1]));
                    context.waitFor(client -> timeline.bufferedSamples() >= 24000);
                    var house = context.computeOnClient(client -> {
                        if (!timeline.start(24000)) throw new AssertionError("Station did not rebuffer");
                        var sources = new java.util.ArrayList<PcmSound>();
                        for (int i = 0; i < 32; i++) sources.add(SpatialAudio.play(new Vec3(0.5, 102.6, 0.5), timeline.openReader(), 1, -1));
                        return sources;
                    });
                    try {
                        context.waitFor(client -> house.stream().allMatch(sound -> !sound.isStopped() && client.getSoundManager().isActive(sound)));
                    } finally { context.runOnClient(client -> house.forEach(PcmSound::stopPlayback)); }
                } finally {
                    context.runOnClient(client -> { sounds[0].stopPlayback(); sounds[1].stopPlayback(); });
                    worker.shutdownNow();
                }
            }
        }
        context.waitFor(client -> SpatialAudio.musicGain() == 1);
        radio.spacia.GameTestCompletion.passed(getClass());
    }
}
