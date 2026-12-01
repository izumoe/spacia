package radio.spacia.client.audio;

import radio.spacia.GameTestNetwork;
import java.nio.ByteBuffer;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import radio.spacia.radio.SpeakerChannel;

/** Real sound channels share one station timeline but retain their own directional gain. */
public final class SpeakerAudioGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            world.getServer().runCommand("fill -8 100 -3 8 104 3 minecraft:air");
            world.getServer().runCommand("fill -8 100 -3 8 100 3 minecraft:stone");
            world.getServer().runCommand("gamemode spectator @p");
            world.getServer().runCommand("tp @p 5.5 101 0.5 90 0");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitTicks(10);
            try (var timeline = new PcmTimeline(72000); var worker = Executors.newSingleThreadScheduledExecutor()) {
                short[] tone = new short[1920];
                long[] time = {0};
                worker.scheduleAtFixedRate(() -> {
                    for (int i = 0; i < 960; i++) {
                        tone[2 * i] = (short)(6000 * Math.sin(2 * Math.PI * 440 * (time[0] + i) / 48000));
                        tone[2 * i + 1] = (short)(6000 * Math.sin(2 * Math.PI * 880 * (time[0] + i) / 48000));
                    }
                    timeline.offer(tone, time[0], 2); time[0] += tone.length / 2;
                }, 0, 20, TimeUnit.MILLISECONDS);
                context.waitFor(client -> timeline.bufferedSamples() >= 24000);
                ObservedInput[] inputs = new ObservedInput[2];
                PcmSound[] sounds = context.computeOnClient(client -> {
                    client.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.2);
                    client.options.getSoundSourceOptionInstance(SoundSource.BLOCKS).set(1.0);
                    if (!timeline.start(24000)) throw new AssertionError("Station did not prebuffer");
                    var position = new Vec3(0.5, 102.6, 0.5);
                    inputs[0] = new ObservedInput(timeline.openReader(SpeakerChannel.LEFT));
                    inputs[1] = new ObservedInput(timeline.openReader(SpeakerChannel.RIGHT));
                    return new PcmSound[]{SpatialAudio.play(position, inputs[0], 100, 4, 2),
                            SpatialAudio.play(position, inputs[1], 100, -1, 0)};
                });
                try {
                    context.waitFor(client -> client.getSoundManager().isActive(sounds[0]) && client.getSoundManager().isActive(sounds[1]));
                    context.waitFor(client -> inputs[0].samples() >= 9600 && inputs[1].samples() >= 9600);
                    if (Math.abs(inputs[0].frequency() - 440) > 10 || Math.abs(inputs[1].frequency() - 880) > 10)
                        throw new AssertionError("Native sound sources must consume their distinct stereo channels");
                    context.waitFor(client -> sounds[0].audibility() > 0.1f && Math.abs(sounds[0].audibility() - sounds[1].audibility()) < 0.01f);
                    world.getServer().runCommand("tp @p 1.5 105 0.5 90 0");
                    GameTestNetwork.waitForClientboundPackets(context, world.getServer());
                    context.waitFor(client -> sounds[0].audibility() > 0.1f && Math.abs(sounds[0].audibility() / sounds[1].audibility() - 1) < 0.01f);
                    world.getServer().runCommand("tp @p 1.5 97 0.5 90 0");
                    GameTestNetwork.waitForClientboundPackets(context, world.getServer());
                    context.waitFor(client -> sounds[1].audibility() > 0 && Math.abs(sounds[0].audibility() / sounds[1].audibility() - 0.15f) < 0.01f);
                    world.getServer().runCommand("tp @p -4.5 101 0.5 -90 0");
                    GameTestNetwork.waitForClientboundPackets(context, world.getServer());
                    context.waitFor(client -> sounds[0].audibility() > 0 && Math.abs(sounds[0].audibility() / sounds[1].audibility() - 0.15f) < 0.01f);
                    context.runOnClient(client -> sounds[0].stopPlayback());
                    context.waitFor(client -> sounds[0].isStopped() && client.getSoundManager().isActive(sounds[1]) && !timeline.isClosed());
                    long rightSamples = inputs[1].samples();
                    context.waitFor(client -> inputs[1].samples() > rightSamples);
                    if (!inputs[0].isClosed() || inputs[1].isClosed()) throw new AssertionError("Stopping one channel must preserve the other reader");
                    context.runOnClient(client -> timeline.clear());
                    context.waitFor(client -> sounds[1].isStopped() && SpatialAudio.musicGain() == 1);
                    context.waitFor(client -> !client.getSoundManager().isActive(sounds[0]) && !client.getSoundManager().isActive(sounds[1]));
                    context.waitFor(client -> timeline.bufferedSamples() >= 24000);
                    var house = context.computeOnClient(client -> {
                        if (!timeline.start(24000)) throw new AssertionError("Station did not rebuffer");
                        var sources = new java.util.ArrayList<PcmSound>();
                        for (int i = 0; i < 32; i++) sources.add(SpatialAudio.play(new Vec3(0.5, 102.6, 0.5),
                                timeline.openReader(i % 2 == 0 ? SpeakerChannel.LEFT : SpeakerChannel.RIGHT), 1, -1, 0));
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

    /** Observes the real sound executor's reads without changing PCM or cursor ownership. */
    private static final class ObservedInput implements PcmInput {
        private final PcmInput input;
        private long samples;
        private long crossings;
        private short previous;

        ObservedInput(PcmInput input) { this.input = input; }

        @Override public synchronized void read(ByteBuffer output) {
            int start = output.position();
            input.read(output);
            for (int i = start; i < output.position(); i += Short.BYTES) {
                short sample = output.getShort(i);
                if (previous <= 0 && sample > 0) crossings++;
                previous = sample; samples++;
            }
        }

        synchronized long samples() { return samples; }
        synchronized double frequency() { return crossings * 48000.0 / samples; }
        @Override public boolean isClosed() { return input.isClosed(); }
        @Override public void close() { input.close(); }
    }
}
