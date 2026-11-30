package radio.spacia.client.radio;

import java.util.ArrayList;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import radio.spacia.client.audio.PcmBuffer;
import radio.spacia.client.audio.PcmSound;
import radio.spacia.client.audio.SpatialAudio;
import radio.spacia.protocol.RadioLink;
import radio.spacia.radio.RadioBlockEntity;
import radio.spacia.radio.RadioContent;
import radio.spacia.radio.RadioGameplay;

/** Exhausts real native handles, then checks restrained retries and recovery when handles return. */
public final class SpeakerPressureCheck {
    public static void run(ClientGameTestContext context, TestServerContext server, BlockPos extraPos, UUID station, UUID group) {
        var fillers = new ArrayList<PcmSound>();
        var attempts = new ArrayList<PcmSound>();
        boolean[] placed = {false};
        SoundEventListener listener = (sound, event, range) -> {
            if (sound instanceof PcmSound pcm && pcm.getX() == extraPos.getX() + 0.5 && pcm.getZ() == extraPos.getZ() + 0.5) attempts.add(pcm);
        };
        context.runOnClient(client -> client.getSoundManager().addListener(listener));
        try {
            context.runOnClient(client -> {
                var far = new Vec3(10000.5, 101, 10000.5);
                for (int i = 0; i < 512; i++) {
                    var filler = SpatialAudio.play(far, new PcmBuffer(1), 0);
                    if (filler.isStopped()) return;
                    fillers.add(filler);
                }
                throw new AssertionError("Native source budget exceeded the bounded pressure fixture");
            });
            server.runOnServer(game -> {
                if (!game.overworld().getBlockState(extraPos).isAir()) throw new AssertionError("Pressure speaker position was occupied");
                var player = game.getPlayerList().getPlayers().getFirst();
                game.overworld().setBlock(extraPos, RadioContent.MULTIROOM.defaultBlockState(), 3);
                placed[0] = true;
                var speaker = (RadioBlockEntity)game.overworld().getBlockEntity(extraPos);
                speaker.claim(player.getUUID());
                RadioGameplay.link(player, new RadioLink(extraPos, speaker.id(), group));
                if (!speaker.enabled() || !station.equals(speaker.station())) throw new AssertionError("Pressure speaker did not join the playing station");
            });
            context.waitFor(client -> !attempts.isEmpty(), 100);
            context.runOnClient(client -> {
                if (!attempts.getFirst().isStopped()) throw new AssertionError("Pressure fixture did not exhaust native handles");
            });
            context.waitTicks(10);
            context.runOnClient(client -> {
                if (attempts.size() != 1) throw new AssertionError("Exhausted speaker retried every tick: " + attempts.size() + " attempts");
                fillers.forEach(PcmSound::stopPlayback);
            });
            context.waitFor(client -> attempts.stream().anyMatch(sound -> !sound.isStopped() && client.getSoundManager().isActive(sound)), 100);
        } finally {
            try {
                if (placed[0]) server.runOnServer(game -> game.overworld().setBlock(extraPos, Blocks.AIR.defaultBlockState(), 3));
            } finally {
                context.runOnClient(client -> {
                    client.getSoundManager().removeListener(listener);
                    fillers.forEach(PcmSound::stopPlayback);
                });
            }
        }
    }

    private SpeakerPressureCheck() {}
}
