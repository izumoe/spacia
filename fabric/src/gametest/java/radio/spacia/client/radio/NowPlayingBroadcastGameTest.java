package radio.spacia.client.radio;

import radio.spacia.GameTestNetwork;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import radio.spacia.client.audio.ClientRadioSettings;
import radio.spacia.integration.client.RadioStreamClient;
import radio.spacia.radio.RadioBlockEntity;
import radio.spacia.station.StationCatalog;

/** Exercises real HTTP metadata, AAC ingest, station delivery and audible HUD selection. */
public final class NowPlayingBroadcastGameTest implements FabricClientGameTest {
    private static final BlockPos POS = new BlockPos(2, 101, 0);

    @Override public void runTest(ClientGameTestContext context) {
        int originalVolume = ClientRadioSettings.volume();
        double master = context.computeOnClient(client -> client.options.getSoundSourceOptionInstance(SoundSource.MASTER).get());
        double blocks = context.computeOnClient(client -> client.options.getSoundSourceOptionInstance(SoundSource.BLOCKS).get());
        var metadata = new AtomicReference<>(block("Artist - First track"));
        HttpServer http;
        try { http = fixture(metadata); }
        catch (IOException failure) { throw new AssertionError(failure); }
        http.start();
        try (var world = context.worldBuilder().create()) {
            var server = world.getServer();
            server.runCommand("fill -3 100 -3 8 105 3 minecraft:air");
            server.runCommand("fill -3 100 -3 8 100 3 minecraft:stone");
            server.runCommand("gamemode creative @p");
            server.runCommand("tp @p 5.5 101 0.5 90 0");
            server.runCommand("setblock 2 101 0 spatial_radio:multiroom_speaker");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.runOnClient(client -> {
                ClientRadioSettings.setVolume(100);
                client.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.2);
                client.options.getSoundSourceOptionInstance(SoundSource.BLOCKS).set(1.0);
            });
            UUID station = server.computeOnServer(game -> {
                var player = game.getPlayerList().getPlayers().getFirst();
                var entry = StationCatalog.get(game).create(player.getUUID(), "Metadata fixture",
                        "http://127.0.0.1:" + http.getAddress().getPort() + "/radio", false);
                var radio = (RadioBlockEntity)game.overworld().getBlockEntity(POS);
                radio.claim(player.getUUID());
                radio.configure(player.getUUID(), entry.id(), true, 100);
                return entry.id();
            });
            context.waitFor(client -> radio.spacia.client.audio.SpatialAudio.musicGain() < 0.99f, 400);
            context.waitFor(client -> "Artist - First track".equals(RadioStreamClient.nowPlaying().title()), 400);
            metadata.set(block("Artist - Second track"));
            context.waitFor(client -> "Artist - Second track".equals(RadioStreamClient.nowPlaying().title()), 200);
            metadata.set(block(""));
            context.waitFor(client -> RadioStreamClient.nowPlaying().title().isEmpty(), 40);
            metadata.set(block("Artist - Current track"));
            context.waitFor(client -> "Artist - Current track".equals(RadioStreamClient.nowPlaying().title()), 200);
            server.runCommand("tp @p 200 101 200");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitFor(client -> RadioStreamClient.nowPlaying().title().isEmpty(), 100);
            metadata.set(block("Artist - While away"));
            context.waitTicks(15);
            context.runOnClient(client -> check(RadioStreamClient.nowPlaying().title().isEmpty(), "Out-of-range metadata reached the HUD"));
            server.runCommand("tp @p 5.5 101 0.5 90 0");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitFor(client -> "Artist - While away".equals(RadioStreamClient.nowPlaying().title()), 300);
            context.runOnClient(client -> client.gui.getChat().clearMessages(false));
            context.takeScreenshot("radio-broadcast-now-playing");
            server.runOnServer(game -> {
                var radio = (RadioBlockEntity)game.overworld().getBlockEntity(POS);
                radio.configure(game.getPlayerList().getPlayers().getFirst().getUUID(), station, false, 100);
            });
            context.waitFor(client -> RadioStreamClient.nowPlaying().title().isEmpty(), 100);
        } finally {
            http.stop(0);
            context.runOnClient(client -> {
                RadioStreamClient.stop();
                ClientRadioSettings.setVolume(originalVolume);
                client.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(master);
                client.options.getSoundSourceOptionInstance(SoundSource.BLOCKS).set(blocks);
            });
        }
        radio.spacia.GameTestCompletion.passed(getClass());
    }

    private static HttpServer fixture(AtomicReference<byte[]> metadata) throws IOException {
        byte[] audio;
        try (var input = NowPlayingBroadcastGameTest.class.getResourceAsStream("/radio/spacia/ingest/tone-stereo.aac")) {
            if (input == null) throw new IOException("Missing AAC fixture");
            audio = input.readAllBytes();
        }
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/radio", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "audio/aac");
            exchange.getResponseHeaders().set("icy-metaint", "256");
            exchange.sendResponseHeaders(200, 0);
            try (var output = exchange.getResponseBody()) {
                int offset = 0, remaining = 256;
                long started = System.nanoTime(), frames = 0;
                while (!Thread.currentThread().isInterrupted()) {
                    int length = (audio[offset + 3] & 3) << 11 | (audio[offset + 4] & 255) << 3 | (audio[offset + 5] & 255) >>> 5;
                    int end = offset + length;
                    while (offset < end) {
                        int count = Math.min(end - offset, remaining);
                        output.write(audio, offset, count); offset += count; remaining -= count;
                        if (remaining == 0) { output.write(metadata.get()); remaining = 256; }
                    }
                    output.flush();
                    if (offset == audio.length) offset = 0;
                    long due = started + ++frames * 1024 * 1_000_000_000L / 44100;
                    long delay = due - System.nanoTime();
                    if (delay > 0) LockSupport.parkNanos(delay);
                }
            } catch (IOException disconnected) { }
            finally { exchange.close(); }
        });
        return server;
    }

    private static byte[] block(String title) {
        byte[] text = ("StreamTitle='" + title + "';").getBytes(StandardCharsets.UTF_8);
        int size = (text.length + 15) / 16;
        byte[] block = new byte[1 + size * 16];
        block[0] = (byte)size;
        System.arraycopy(text, 0, block, 1, text.length);
        return block;
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
