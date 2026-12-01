package radio.spacia.radio;

import radio.spacia.GameTestNetwork;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import radio.spacia.client.audio.ClientRadioSettings;
import radio.spacia.config.ServerRadioConfig;
import radio.spacia.integration.RadioStreamServer;
import radio.spacia.integration.client.RadioStreamClient;

/** Actual server startup and join packets apply one configuration to both sides. */
public final class ServerRadioSettingsGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        Path file = context.computeOnClient(client -> client.gameDirectory.toPath().resolve("config/spatial_radio-server.json"));
        byte[] previous;
        try { previous = Files.exists(file) ? Files.readAllBytes(file) : null; }
        catch (IOException error) { throw new AssertionError("Cannot preserve isolated server radio settings", error); }
        try {
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, """
                    {
                      "maxActiveStations": 1,
                      "maxStationsPerPlayer": 1,
                      "maxEmittersPerPlayer": 2,
                      "maxTotalEmitters": 3,
                      "audibleRange": 12,
                      "idleGraceSeconds": 0
                    }
                    """);
            } catch (IOException error) { throw new AssertionError("Cannot prepare isolated server radio settings", error); }
            try (var world = context.worldBuilder().create()) {
                world.getServer().runOnServer(server -> {
                    check(server.getServerDirectory().resolve("config/spatial_radio-server.json").toAbsolutePath().normalize()
                            .equals(file.toAbsolutePath().normalize()), "Test configuration did not use the server's actual directory");
                    var transport = RadioStreamServer.get(server);
                    check(transport.settings().equals(new ServerRadioConfig(1, 1, 2, 3, 12, 0)), "Server startup ignored configured audio budgets");
                    check(transport == RadioStreamServer.get(server), "World did not retain its shared media service");
                });
                GameTestNetwork.waitForClientboundPackets(context, world.getServer());
                context.waitFor(client -> ClientRadioSettings.range() == 12 && maxStations() == 1);
            }
            context.waitFor(client -> client.level == null && ClientRadioSettings.range() == 48 && maxStations() == 4);
        } finally {
            try {
                if (previous == null) Files.deleteIfExists(file);
                else Files.write(file, previous);
            } catch (IOException error) { throw new AssertionError("Cannot restore isolated server radio settings", error); }
        }
        radio.spacia.GameTestCompletion.passed(getClass());
    }

    private static int maxStations() {
        try {
            var field = RadioStreamClient.class.getDeclaredField("maxStations");
            field.setAccessible(true);
            return field.getInt(null);
        } catch (ReflectiveOperationException error) { throw new AssertionError("Cannot inspect client station budget", error); }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
