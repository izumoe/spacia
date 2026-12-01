package radio.spacia.client.radio;

import radio.spacia.GameTestNetwork;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import radio.spacia.client.audio.ClientRadioSettings;
import radio.spacia.radio.RadioBlockEntity;
import radio.spacia.radio.RadioContent;
import radio.spacia.radio.RadioGameplay;
import radio.spacia.station.StationCatalog;

public final class FavouriteStationsGameTest implements FabricClientGameTest {
    private static final BlockPos POS = new BlockPos(2, 101, 0);
    private static final List<String> STATIONS = List.of("Alpha", "Bravo", "Charlie", "Public alpha", "Public zulu", "Hidden");

    @Override public void runTest(ClientGameTestContext context) {
        var settings = context.computeOnClient(client -> client.gameDirectory.toPath().resolve("config/spatial_radio-client.json"));
        byte[] original;
        try { original = Files.isRegularFile(settings) ? Files.readAllBytes(settings) : null; }
        catch (IOException failure) { throw new AssertionError(failure); }
        context.runOnClient(client -> { client.options.guiScale().set(1); client.resizeGui(); });
        try (var world = context.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("fill -3 100 -3 8 105 3 minecraft:air");
            server.runCommand("fill -3 100 -3 8 100 3 minecraft:stone");
            server.runCommand("gamemode creative @p");
            server.runCommand("tp @p 5.5 101 0.5 90 0");
            server.runCommand("setblock 2 101 0 spatial_radio:radio");
            var ids = server.computeOnServer(game -> {
                var owner = game.getPlayerList().getPlayers().getFirst().getUUID();
                var foreign = UUID.randomUUID();
                var catalog = StationCatalog.get(game);
                return List.of(catalog.create(owner, "Alpha", "https://example.com/a", false).id(),
                        catalog.create(owner, "Bravo", "https://example.com/b", false).id(),
                        catalog.create(owner, "Charlie", "https://example.com/c", false).id(),
                        catalog.create(foreign, "Public alpha", "https://example.com/d", true).id(),
                        catalog.create(foreign, "Public zulu", "https://example.com/e", true).id(),
                        catalog.create(foreign, "Hidden", "https://example.com/f", false).id());
            });
            context.runOnClient(client -> {
                ClientRadioSettings.initialize(settings.resolveSibling("favourites-game-test.json"));
                ClientRadioSettings.setFavourite(ids.get(5), true);
            });
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitTicks(5);
            server.runOnServer(game -> {
                var player = game.getPlayerList().getPlayers().getFirst();
                var radio = (RadioBlockEntity)game.overworld().getBlockEntity(POS);
                radio.claim(player.getUUID());
                radio.configure(player.getUUID(), ids.get(0), false, 37);
                RadioGameplay.open(player, radio);
            });
            context.waitForScreen(RadioScreen.class);
            context.runOnClient(client -> {
                var screen = (RadioScreen)client.screen;
                check(rows(screen).equals(List.of("Alpha", "Bravo", "Charlie")), "Mine filter included foreign favourites or changed station order");
                check(!station(screen, "Alpha").active, "Selected station remained selectable");
                clickStar(screen, "Charlie");
                check(rows(screen).equals(List.of("Charlie", "Alpha", "Bravo")), "Favourite did not move first or preserve other order");
                check(ClientRadioSettings.isFavourite(ids.get(2)), "Star did not favourite the station");
                clickStar(screen, "Alpha");
                check(rows(screen).equals(List.of("Alpha", "Charlie", "Bravo")), "Favourites did not retain server order");
                check(!station(screen, "Alpha").active, "Starring the selected station changed the selection");
                clickStar(screen, "Charlie");
                check(rows(screen).equals(List.of("Alpha", "Bravo", "Charlie")), "Removing a favourite did not restore station order");
                check(!ClientRadioSettings.isFavourite(ids.get(2)), "Removing the star kept the favourite");
            });
            var screen = context.computeOnClient(client -> client.screen);
            context.waitTicks(5);
            check(context.computeOnClient(client -> client.screen == screen), "Starring a station sent a radio configuration");
            context.clickScreenButton("Public");
            context.runOnClient(client -> {
                var radio = (RadioScreen)client.screen;
                check(rows(radio).equals(List.of("Public alpha", "Public zulu")), "Public filter included private favourites");
                clickStar(radio, "Public zulu");
                check(rows(radio).equals(List.of("Public zulu", "Public alpha")), "Public favourite did not move first");
                check(!button(radio, "Public").active, "Starring changed the active filter");
                ClientRadioSettings.initialize(settings.resolveSibling("favourites-game-test.json"));
                check(ClientRadioSettings.isFavourite(ids.get(0)) && ClientRadioSettings.isFavourite(ids.get(4))
                        && !ClientRadioSettings.isFavourite(ids.get(2)), "Favourites did not persist independently");
            });
            server.runOnServer(game -> {
                var radio = (RadioBlockEntity)game.overworld().getBlockEntity(POS);
                check(ids.get(0).equals(radio.station()) && !radio.enabled() && radio.volume() == 37,
                        "Starring changed the station, power or volume");
            });
            context.takeScreenshot("radio-favourite-stations");
            context.clickScreenButton("Done");
            context.waitFor(client -> client.screen == null);
            server.runOnServer(game -> {
                var player = game.getPlayerList().getPlayers().getFirst();
                game.overworld().setBlock(POS, Blocks.AIR.defaultBlockState(), 3);
                game.overworld().setBlock(POS, RadioContent.RADIO.defaultBlockState(), 3);
                var radio = (RadioBlockEntity)game.overworld().getBlockEntity(POS);
                radio.claim(UUID.randomUUID());
                RadioGameplay.open(player, radio);
            });
            context.waitFor(client -> client.screen instanceof RadioScreen radio && !radio.data.editable());
            context.runOnClient(client -> {
                var radio = (RadioScreen)client.screen;
                check(!station(radio, "Alpha").active, "Foreign radio allowed station changes");
                clickStar(radio, "Bravo");
                check(ClientRadioSettings.isFavourite(ids.get(1)), "Foreign radio prevented a personal favourite");
            });
            context.clickScreenButton("Done");
        } finally {
            try {
                Files.deleteIfExists(settings.resolveSibling("favourites-game-test.json"));
                if (original == null) Files.deleteIfExists(settings);
                else Files.write(settings, original);
            } catch (IOException failure) { throw new AssertionError(failure); }
            context.runOnClient(client -> ClientRadioSettings.initialize(settings));
            context.restoreDefaultGameOptions();
        }
        radio.spacia.GameTestCompletion.passed(getClass());
    }

    private static List<String> rows(RadioScreen screen) {
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .map(button -> button.getMessage().getString()).filter(STATIONS::contains).toList();
    }

    private static Button button(RadioScreen screen, String label) {
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.getMessage().getString().equals(label)).findFirst().orElseThrow();
    }

    private static Button station(RadioScreen screen, String name) { return button(screen, name); }

    private static void clickStar(RadioScreen screen, String name) {
        var row = station(screen, name);
        var star = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(button -> button.getY() == row.getY() && button.getX() > row.getX()).findFirst().orElseThrow();
        check(star.active && (star.getMessage().getString().equals("★") || star.getMessage().getString().equals("☆")),
                "Station star was disabled or had a verbose label");
        var mouse = new MouseButtonEvent(star.getX() + star.getWidth() / 2.0, star.getY() + 10, new MouseButtonInfo(0, 0));
        star.onClick(mouse, false);
        star.onRelease(mouse);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
