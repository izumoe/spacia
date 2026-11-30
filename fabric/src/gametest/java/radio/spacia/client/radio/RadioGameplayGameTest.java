package radio.spacia.client.radio;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import radio.spacia.client.audio.SpatialAudio;
import radio.spacia.protocol.RadioConfigure;
import radio.spacia.radio.RadioBlockEntity;
import radio.spacia.radio.RadioContent;
import radio.spacia.radio.RadioGameplay;
import radio.spacia.station.StationCatalog;

public final class RadioGameplayGameTest implements FabricClientGameTest {
    private static final BlockPos POS = new BlockPos(2, 101, 0);

    @Override
    public void runTest(ClientGameTestContext context) {
        TestWorldSave saved;
        UUID station;
        try (var world = context.worldBuilder().create()) {
            saved = world.getWorldSave();
            var server = world.getServer();
            server.runCommand("fill -3 100 -3 8 105 3 minecraft:air");
            server.runCommand("fill -3 100 -3 8 100 3 minecraft:stone");
            server.runCommand("gamemode creative @p");
            server.runCommand("tp @p 5.5 101 0.5 90 0");
            server.runCommand("setblock 2 101 0 spatial_radio:radio[facing=east]");
            world.getConnection().waitForClientboundPackets();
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
            server.waitFor(game -> {
                var radio = (RadioBlockEntity)game.overworld().getBlockEntity(POS);
                return radio.station() != null && !radio.enabled();
            });
            station = server.computeOnServer(game -> ((RadioBlockEntity)game.overworld().getBlockEntity(POS)).station());
            server.runOnServer(game -> {
                var player = game.getPlayerList().getPlayers().getFirst();
                var catalog = StationCatalog.get(game);
                var radio = (RadioBlockEntity)game.overworld().getBlockEntity(POS);
                if (!radio.canEdit(player.getUUID())) throw new AssertionError("Interacting did not claim the radio");
                if (catalog.findSelectable(UUID.randomUUID(), station).isPresent()) throw new AssertionError("New station was public");
                UUID outsider = UUID.randomUUID();
                var hidden = catalog.create(outsider, "Hidden", "https://example.com/hidden", false);
                RadioGameplay.configure(player, new RadioConfigure(POS, radio.id(), hidden.id(), false, 10));
                if (!station.equals(radio.station()) || radio.volume() != 100) throw new AssertionError("Forged private selection changed the radio");
                catalog.update(player.getUUID(), station, "Late night", "https://example.com/radio.mp3", true);
                if (catalog.findSelectable(outsider, station).isEmpty()) throw new AssertionError("Public station was hidden");
                RadioGameplay.configure(player, new RadioConfigure(POS, radio.id(), station, false, 100));
                game.getDataStorage().saveAndJoin();
            });
            context.waitTicks(3);
            context.takeScreenshot("radio-station-picker");
            context.clickScreenButton("Done");
            context.waitFor(client -> client.gui.screen() == null);
            context.waitTicks(2);
            context.takeScreenshot("radio-block");
            if ("true".equals(System.getenv("SPATIAL_RADIO_LIVE_SMOKE"))) {
                server.runOnServer(game -> {
                    var player = game.getPlayerList().getPlayers().getFirst();
                    var catalog = StationCatalog.get(game);
                    catalog.update(player.getUUID(), station, "Late night", "https://icecast.radiofrance.fr/fip-midfi.mp3", false);
                    var radio = (RadioBlockEntity)game.overworld().getBlockEntity(POS);
                    RadioGameplay.configure(player, new RadioConfigure(POS, radio.id(), station, true, 100));
                    game.overworld().setBlock(POS.offset(0, 0, 2), RadioContent.RADIO.defaultBlockState(), 3);
                    var second = (RadioBlockEntity)game.overworld().getBlockEntity(POS.offset(0, 0, 2));
                    second.claim(player.getUUID());
                    RadioGameplay.configure(player, new RadioConfigure(second.getBlockPos(), second.id(), station, true, 50));
                });
                context.waitFor(client -> SpatialAudio.musicGain() < 0.99f, 600);
                server.runCommand("fill 3 101 -2 3 105 4 minecraft:white_wool");
                world.getConnection().waitForClientboundPackets();
                context.waitFor(client -> SpatialAudio.musicGain() == 1);
                server.runCommand("fill 3 101 -2 3 105 4 minecraft:air");
                world.getConnection().waitForClientboundPackets();
                context.waitFor(client -> SpatialAudio.musicGain() < 0.99f);
                server.runCommand("setblock 2 101 0 minecraft:air");
                server.runCommand("setblock 2 101 2 minecraft:air");
                context.waitFor(client -> SpatialAudio.musicGain() == 1);
            }
        }
        context.waitFor(client -> SpatialAudio.musicGain() == 1);
        try (var reopened = saved.open()) {
            reopened.getServer().runOnServer(game -> {
                var player = game.getPlayerList().getPlayers().getFirst();
                var loaded = StationCatalog.get(game).findSelectable(player.getUUID(), station).orElseThrow();
                if (!loaded.name().equals("Late night")) throw new AssertionError("Station did not survive world reopening");
                if (!"true".equals(System.getenv("SPATIAL_RADIO_LIVE_SMOKE"))) {
                    var radio = (RadioBlockEntity)game.overworld().getBlockEntity(POS);
                    if (radio == null || !station.equals(radio.station()) || !radio.canEdit(player.getUUID())) {
                        throw new AssertionError("Radio did not survive world reopening");
                    }
                }
            });
        }
    }
}
