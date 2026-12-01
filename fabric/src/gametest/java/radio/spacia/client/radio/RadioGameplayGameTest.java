package radio.spacia.client.radio;

import radio.spacia.GameTestNetwork;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.UUID;
import java.util.ArrayList;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import radio.spacia.client.audio.SpatialAudio;
import radio.spacia.client.audio.PcmSound;
import radio.spacia.protocol.RadioConfigure;
import radio.spacia.protocol.RadioChannelConfigure;
import radio.spacia.protocol.RadioLink;
import radio.spacia.protocol.GroupSave;
import radio.spacia.protocol.GroupDelete;
import radio.spacia.radio.RadioBlockEntity;
import radio.spacia.radio.RadioContent;
import radio.spacia.radio.RadioGameplay;
import radio.spacia.radio.SpeakerChannel;
import radio.spacia.station.StationCatalog;
import radio.spacia.station.SpeakerGroups;

public final class RadioGameplayGameTest implements FabricClientGameTest {
    private static final BlockPos POS = new BlockPos(2, 101, 0);

    @Override
    public void runTest(ClientGameTestContext context) {
        TestWorldSave saved;
        UUID station;
        UUID group;
        try (var world = context.worldBuilder().create()) {
            saved = world.getWorldSave();
            var server = world.getServer();
            server.runCommand("fill -3 100 -3 8 105 3 minecraft:air");
            server.runCommand("fill -3 100 -3 8 100 3 minecraft:stone");
            server.runCommand("gamemode creative @p");
            server.runCommand("tp @p 5.5 101 0.5 90 0");
            server.runCommand("setblock 2 101 0 spatial_radio:radio[rotation=4]");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitTicks(10);
            context.getInput().lookAt(POS);
            context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            context.waitForScreen(RadioScreen.class);
            context.clickScreenButton("New station");
            context.waitForScreen(StationScreen.class);
            context.getInput().typeChars("Late night");
            context.getInput().pressKey(InputConstants.KEY_TAB);
            context.getInput().typeChars("https://example.com/radio.mp3");
            context.takeScreenshot("radio-station-editor");
            context.clickScreenButton("Save");
            context.waitForScreen(RadioScreen.class);
            context.clickScreenButton("Late night");
            context.waitFor(client -> client.screen instanceof RadioScreen radio
                    && radio.data.station() != null && !radio.data.enabled());
            station = server.computeOnServer(game -> ((RadioBlockEntity)game.overworld().getBlockEntity(POS)).station());
            context.clickScreenButton("Mono");
            context.waitFor(client -> client.screen instanceof RadioScreen radio && radio.data.channel() == SpeakerChannel.LEFT);
            context.clickScreenButton("Left");
            context.waitFor(client -> client.screen instanceof RadioScreen radio && radio.data.channel() == SpeakerChannel.RIGHT);
            context.clickScreenButton("Right");
            context.waitFor(client -> client.screen instanceof RadioScreen radio && radio.data.channel() == SpeakerChannel.MONO);
            context.clickScreenButton("Mono");
            context.waitFor(client -> client.screen instanceof RadioScreen radio && radio.data.channel() == SpeakerChannel.LEFT);
            server.runOnServer(game -> {
                var radio = (RadioBlockEntity)game.overworld().getBlockEntity(POS);
                if (radio.channel() != SpeakerChannel.LEFT) throw new AssertionError("Channel control did not reach the server");
            });
            context.takeScreenshot("speaker-left-channel");
            context.clickScreenButton("Link speakers");
            context.waitForScreen(RadioGroupScreen.class);
            context.clickScreenButton("New group");
            context.getInput().typeChars("Downstairs");
            context.takeScreenshot("speaker-group-editor");
            context.clickScreenButton("Save");
            context.waitForScreen(RadioScreen.class);
            group = server.computeOnServer(game -> ((RadioBlockEntity)game.overworld().getBlockEntity(POS)).group());
            server.runOnServer(game -> {
                var player = game.getPlayerList().getPlayers().getFirst();
                game.overworld().setBlock(POS.offset(0, 0, 2), RadioContent.MULTIROOM.defaultBlockState(), 3);
                var second = (RadioBlockEntity)game.overworld().getBlockEntity(POS.offset(0, 0, 2));
                second.claim(player.getUUID());
                RadioGameplay.channel(player, new RadioChannelConfigure(second.getBlockPos(), second.id(), SpeakerChannel.RIGHT));
                RadioGameplay.link(player, new RadioLink(second.getBlockPos(), second.id(), group));
                var first = (RadioBlockEntity)game.overworld().getBlockEntity(POS);
                RadioGameplay.configure(player, new RadioConfigure(POS, first.id(), station, true, 45));
                if (!second.enabled() || !station.equals(second.station()) || second.volume() != 100) throw new AssertionError("Group did not share station/power with separate volume");
                RadioGameplay.configure(player, new RadioConfigure(second.getBlockPos(), second.id(), station, false, 70));
                if (first.enabled() || first.volume() != 45 || second.volume() != 70) throw new AssertionError("Group power or local volume was not respected");
                if (first.channel() != SpeakerChannel.LEFT || second.channel() != SpeakerChannel.RIGHT) throw new AssertionError("Linked controls overwrote local channels");
                RadioGameplay.channel(player, new RadioChannelConfigure(POS, first.id(), SpeakerChannel.MONO));
                if (second.channel() != SpeakerChannel.RIGHT || first.enabled() || second.enabled()
                        || first.volume() != 45 || second.volume() != 70 || !station.equals(first.station()) || !station.equals(second.station())) {
                    throw new AssertionError("A channel change altered shared playback or another speaker");
                }
                RadioGameplay.channel(player, new RadioChannelConfigure(POS, first.id(), SpeakerChannel.LEFT));
                RadioGameplay.channel(player, new RadioChannelConfigure(POS, UUID.randomUUID(), SpeakerChannel.RIGHT));
                if (first.channel() != SpeakerChannel.LEFT) throw new AssertionError("A stale radio identity changed its channel");
                RadioGameplay.channel(player, new RadioChannelConfigure(POS.above(), first.id(), SpeakerChannel.RIGHT));
                if (first.channel() != SpeakerChannel.LEFT) throw new AssertionError("A request for a missing radio changed its channel");
                var shared = SpeakerGroups.get(game).find(player.getUUID(), group).orElseThrow();
                if (shared.enabled() || !station.equals(shared.station())) throw new AssertionError("Group settings were not authoritative");
            });
            server.runOnServer(game -> {
                var player = game.getPlayerList().getPlayers().getFirst();
                var catalog = StationCatalog.get(game);
                var radio = (RadioBlockEntity)game.overworld().getBlockEntity(POS);
                if (!radio.canEdit(player.getUUID())) throw new AssertionError("Interacting did not claim the radio");
                if (catalog.findSelectable(UUID.randomUUID(), station).isPresent()) throw new AssertionError("New station was public");
                UUID outsider = UUID.randomUUID();
                var foreignPos = POS.offset(1, 0, 0);
                game.overworld().setBlock(foreignPos, RadioContent.BOOKSHELF.defaultBlockState(), 3);
                var foreignRadio = (RadioBlockEntity)game.overworld().getBlockEntity(foreignPos);
                foreignRadio.claim(outsider);
                RadioGameplay.channel(player, new RadioChannelConfigure(foreignPos, foreignRadio.id(), SpeakerChannel.RIGHT));
                if (foreignRadio.channel() != SpeakerChannel.MONO) throw new AssertionError("Another owner's channel could be changed");
                foreignRadio.channel(outsider, SpeakerChannel.LEFT);
                var distantPos = POS.offset(20, 0, 0);
                game.overworld().getChunkAt(distantPos);
                game.overworld().setBlock(distantPos, RadioContent.BOOKSHELF.defaultBlockState(), 3);
                var distant = (RadioBlockEntity)game.overworld().getBlockEntity(distantPos);
                distant.claim(player.getUUID());
                RadioGameplay.channel(player, new RadioChannelConfigure(distantPos, distant.id(), SpeakerChannel.RIGHT));
                if (distant.channel() != SpeakerChannel.MONO) throw new AssertionError("A distant speaker could be configured");
                var hidden = catalog.create(outsider, "Hidden", "https://example.com/hidden", false);
                RadioGameplay.configure(player, new RadioConfigure(POS, radio.id(), hidden.id(), false, 10));
                if (!station.equals(radio.station()) || radio.volume() != 45) throw new AssertionError("Forged private selection changed the radio");
                var foreign = SpeakerGroups.get(game).create(outsider, "Private group", hidden.id(), false);
                RadioGameplay.link(player, new RadioLink(POS, radio.id(), foreign.id()));
                if (!group.equals(radio.group())) throw new AssertionError("Another owner's group could be joined");
                RadioGameplay.saveGroup(player, new GroupSave(POS, radio.id(), foreign.id(), "Taken"));
                RadioGameplay.deleteGroup(player, new GroupDelete(POS, radio.id(), foreign.id()));
                if (!SpeakerGroups.get(game).find(outsider, foreign.id()).orElseThrow().name().equals("Private group")) {
                    throw new AssertionError("Another owner's group could be edited");
                }
                catalog.update(player.getUUID(), station, "Late night", "https://example.com/radio.mp3", true);
                if (catalog.findSelectable(outsider, station).isEmpty()) throw new AssertionError("Public station was hidden");
                RadioGameplay.configure(player, new RadioConfigure(POS, radio.id(), station, false, 100));
                game.getDataStorage().saveAndJoin();
            });
            server.runCommand("data remove block 3 101 0 channel");
            server.runOnServer(game -> {
                var radio = (RadioBlockEntity)game.overworld().getBlockEntity(POS.offset(1, 0, 0));
                if (radio.channel() != SpeakerChannel.MONO) {
                    throw new AssertionError("A legacy speaker did not default to mono");
                }
                radio.channel(radio.owner(), SpeakerChannel.LEFT);
            });
            server.runCommand("data merge block 3 101 0 {channel:99}");
            server.runOnServer(game -> {
                if (((RadioBlockEntity)game.overworld().getBlockEntity(POS.offset(1, 0, 0))).channel() != SpeakerChannel.MONO) {
                    throw new AssertionError("An invalid saved channel did not default to mono");
                }
                game.overworld().setBlock(POS.offset(1, 0, 0), Blocks.AIR.defaultBlockState(), 3);
                game.overworld().setBlock(POS.offset(20, 0, 0), Blocks.AIR.defaultBlockState(), 3);
            });
            context.waitTicks(3);
            context.takeScreenshot("radio-station-picker");
            context.clickScreenButton("Done");
            context.waitFor(client -> client.screen == null);
            context.waitTicks(2);
            context.takeScreenshot("radio-block");
            if ("true".equals(System.getenv("SPATIAL_RADIO_LIVE_SMOKE"))) {
                var starts = new ArrayList<PcmSound>();
                SoundEventListener listener = (sound, event, range) -> { if (sound instanceof PcmSound pcm) starts.add(pcm); };
                context.runOnClient(client -> client.getSoundManager().addListener(listener));
                try {
                server.runOnServer(game -> {
                    var player = game.getPlayerList().getPlayers().getFirst();
                    var catalog = StationCatalog.get(game);
                    catalog.update(player.getUUID(), station, "Late night", "https://icecast.radiofrance.fr/fip-midfi.mp3", false);
                    var radio = (RadioBlockEntity)game.overworld().getBlockEntity(POS);
                    RadioGameplay.configure(player, new RadioConfigure(POS, radio.id(), station, true, 100));
                    var second = (RadioBlockEntity)game.overworld().getBlockEntity(POS.offset(0, 0, 2));
                    RadioGameplay.configure(player, new RadioConfigure(second.getBlockPos(), second.id(), station, true, 50));
                    for (int z = 3; z <= 6; z++) {
                        var pos = POS.offset(0, 0, z);
                        game.overworld().setBlock(pos, RadioContent.MULTIROOM.defaultBlockState(), 3);
                        var speaker = (RadioBlockEntity)game.overworld().getBlockEntity(pos);
                        speaker.claim(player.getUUID());
                        RadioGameplay.link(player, new RadioLink(pos, speaker.id(), group));
                    }
                });
                context.waitFor(client -> SpatialAudio.musicGain() < 0.99f, 600);
                context.waitFor(client -> starts.stream().filter(sound -> !sound.isStopped() && client.getSoundManager().isActive(sound)).count() == 6, 600);
                SpeakerPressureCheck.run(context, server, POS.offset(0, 0, 1), station, group);
                context.waitFor(client -> starts.stream().filter(sound -> !sound.isStopped() && client.getSoundManager().isActive(sound)).count() == 6);
                var previous = context.computeOnClient(client -> starts.stream().filter(sound -> !sound.isStopped() && client.getSoundManager().isActive(sound)).toList());
                context.runOnClient(client -> client.setScreen(new PauseScreen(true)));
                context.waitFor(client -> client.isPaused() && SpatialAudio.musicGain() == 1);
                context.waitTicks(5);
                context.runOnClient(client -> client.setScreen(null));
                context.waitFor(client -> previous.stream().allMatch(PcmSound::isStopped)
                        && starts.stream().filter(sound -> !sound.isStopped() && client.getSoundManager().isActive(sound)).count() == 6);
                server.runCommand("fill 3 101 -2 3 105 8 minecraft:white_wool");
                GameTestNetwork.waitForClientboundPackets(context, world.getServer());
                context.waitFor(client -> SpatialAudio.musicGain() == 1);
                server.runCommand("fill 3 101 -2 3 105 8 minecraft:air");
                GameTestNetwork.waitForClientboundPackets(context, world.getServer());
                context.waitFor(client -> SpatialAudio.musicGain() < 0.99f);
                server.runCommand("execute as @a run spatialradio stream https://icecast.radiofrance.fr/fip-midfi.mp3");
                context.waitFor(client -> starts.stream().filter(sound -> !sound.isStopped() && client.getSoundManager().isActive(sound)).count() == 7, 600);
                server.runOnServer(game -> {
                    var nether = game.getLevel(Level.NETHER);
                    for (int x = -1; x <= 0; x++) for (int z = -1; z <= 0; z++) nether.getChunk(x, z);
                    for (int x = -3; x <= 8; x++) for (int z = -3; z <= 3; z++) {
                        nether.setBlock(new BlockPos(x, 100, z), Blocks.STONE.defaultBlockState(), 3);
                        for (int y = 101; y <= 105; y++) nether.setBlock(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                    }
                });
                server.runCommand("execute as @a in minecraft:the_nether run tp @s 5.5 101 0.5 90 0");
                server.runOnServer(game -> {
                    var player = game.getPlayerList().getPlayers().getFirst();
                    var nether = game.getLevel(Level.NETHER);
                    nether.setBlock(POS, RadioContent.MULTIROOM.defaultBlockState(), 3);
                    var speaker = (RadioBlockEntity)nether.getBlockEntity(POS);
                    speaker.claim(player.getUUID());
                    RadioGameplay.link(player, new RadioLink(POS, speaker.id(), group));
                });
                context.waitFor(client -> client.level != null && client.level.dimension().equals(Level.NETHER)
                        && starts.stream().filter(sound -> !sound.isStopped() && client.getSoundManager().isActive(sound)).count() == 1, 600);
                server.runCommand("execute as @a in minecraft:overworld run tp @s 5.5 101 0.5 90 0");
                context.waitFor(client -> client.level != null && client.level.dimension().equals(Level.OVERWORLD)
                        && starts.stream().filter(sound -> !sound.isStopped() && client.getSoundManager().isActive(sound)).count() == 6, 600);
                server.runCommand("execute as @a run spatialradio streamstop");
                server.runOnServer(game -> game.getLevel(Level.NETHER).setBlock(POS, Blocks.AIR.defaultBlockState(), 3));
                server.runCommand("fill 2 101 0 2 101 6 minecraft:air");
                context.waitFor(client -> SpatialAudio.musicGain() == 1);
                } finally { context.runOnClient(client -> client.getSoundManager().removeListener(listener)); }
            }
        }
        context.waitFor(client -> SpatialAudio.musicGain() == 1);
        try (var reopened = saved.open()) {
            reopened.getServer().runOnServer(game -> {
                var player = game.getPlayerList().getPlayers().getFirst();
                var loaded = StationCatalog.get(game).findSelectable(player.getUUID(), station).orElseThrow();
                if (!loaded.name().equals("Late night")) throw new AssertionError("Station did not survive world reopening");
                if (!SpeakerGroups.get(game).find(player.getUUID(), group).orElseThrow().name().equals("Downstairs")) throw new AssertionError("Speaker group was not saved");
                if (!"true".equals(System.getenv("SPATIAL_RADIO_LIVE_SMOKE"))) {
                    var radio = (RadioBlockEntity)game.overworld().getBlockEntity(POS);
                    if (radio == null || !station.equals(radio.station()) || !radio.canEdit(player.getUUID())) {
                        throw new AssertionError("Radio did not survive world reopening");
                    }
                    var second = (RadioBlockEntity)game.overworld().getBlockEntity(POS.offset(0, 0, 2));
                    if (!group.equals(radio.group()) || !group.equals(second.group()) || second.volume() != 70) throw new AssertionError("Group membership or separate volume was not saved");
                    if (radio.channel() != SpeakerChannel.LEFT || second.channel() != SpeakerChannel.RIGHT) throw new AssertionError("Speaker channels were not saved");
                }
            });
        }
        radio.spacia.GameTestCompletion.passed(getClass());
    }
}
