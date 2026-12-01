package radio.spacia.client.radio;

import radio.spacia.GameTestNetwork;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.FormattedCharSequence;
import radio.spacia.GameTestCompletion;
import radio.spacia.client.audio.ClientRadioSettings;
import radio.spacia.codecs.OpusCodec;
import radio.spacia.integration.client.RadioStreamClient;
import radio.spacia.media.OpusFrame;
import radio.spacia.protocol.RadioBootstrap;
import radio.spacia.protocol.RadioVoice;
import radio.spacia.protocol.StationNowPlaying;
import radio.spacia.protocol.StationPlayback;
import radio.spacia.radio.SpeakerChannel;
import radio.spacia.transport.CapabilityRegistry;
import radio.spacia.transport.MoqAudioServer;

public final class NowPlayingHudGameTest implements FabricClientGameTest {
    private static final String TITLE = "Artist - Radio track";

    @Override
    public void runTest(ClientGameTestContext context) {
        UUID station = UUID.randomUUID(), lease = UUID.randomUUID(), radio = UUID.randomUUID();
        var capabilities = new CapabilityRegistry(2);
        int personalVolume = context.computeOnClient(client -> ClientRadioSettings.volume());
        double masterVolume = context.computeOnClient(client -> client.options.getSoundSourceOptionInstance(SoundSource.MASTER).get());
        double blocksVolume = context.computeOnClient(client -> client.options.getSoundSourceOptionInstance(SoundSource.BLOCKS).get());
        try (var world = context.worldBuilder().create();
             var endpoint = new MoqAudioServer(new InetSocketAddress("127.0.0.1", 0), capabilities,
                     (requestedLease, requestedStation) -> lease.equals(requestedLease) && station.equals(requestedStation), 1);
             var transmitter = Executors.newSingleThreadScheduledExecutor()) {
            world.getServer().runCommand("gamemode creative @p");
            world.getServer().runCommand("setblock 0 100 1 minecraft:stone");
            world.getServer().runCommand("tp @p 0.5 101 1.5");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            byte[] opus;
            try (var encoder = new OpusCodec.Encoder(1, 64000)) {
                short[] tone = new short[960];
                for (int i = 0; i < tone.length; i++) tone[i] = (short)(6000 * Math.sin(2 * Math.PI * 400 * i / 48000));
                opus = encoder.encode(tone);
            }
            UUID epoch = UUID.randomUUID();
            long[] sequence = {0};
            transmitter.scheduleAtFixedRate(() -> {
                long number = sequence[0]++;
                endpoint.publish(station, new OpusFrame(epoch, number, number * 960, 1, opus));
            }, 0, 20, TimeUnit.MILLISECONDS);
            context.runOnClient(client -> {
                ClientRadioSettings.setVolume(100);
                client.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.2);
                client.options.getSoundSourceOptionInstance(SoundSource.BLOCKS).set(1.0);
                RadioStreamClient.accept(new StationNowPlaying(station, "Stale title"));
                check(RadioStreamClient.nowPlaying().title().isEmpty(), "Unknown station metadata appeared");
                RadioStreamClient.accept(new StationPlayback(bootstrap(endpoint, capabilities, lease, station)));
                RadioStreamClient.accept(new RadioVoice(radio, station, 0.5, 102.5, -1.5, 100, -1, SpeakerChannel.MONO, 0));
                RadioStreamClient.accept(new StationNowPlaying(station, TITLE));
            });
            context.waitFor(client -> TITLE.equals(RadioStreamClient.nowPlaying().title()), 200);
            context.runOnClient(client -> {
                var text = titleText(client);
                check(text != null, "Audible metadata did not produce HUD text");
                int width = client.font.width(TITLE);
                check((int)field(text, "x") == (client.getWindow().getGuiScaledWidth() - width) / 2, "Title was not centered");
                check((int)field(text, "y") == client.getWindow().getGuiScaledHeight() - 45, "Creative title did not use selected item position");
                boolean hidden = client.options.hideGui;
                client.options.hideGui = true;
                try { check(titleText(client) == null, "Hidden HUD still rendered metadata"); }
                finally { client.options.hideGui = hidden; }
            });
            world.getServer().runCommand("setblock 0 102 0 minecraft:white_wool");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitFor(client -> RadioStreamClient.nowPlaying().title().isEmpty(), 40);
            world.getServer().runCommand("setblock 0 102 0 minecraft:air");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitFor(client -> TITLE.equals(RadioStreamClient.nowPlaying().title()), 40);
            world.getServer().runCommand("give @p minecraft:diamond");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitTicks(2);
            context.runOnClient(client -> check(titleText(client) == null, "Metadata overwrote selected item name"));
            world.getServer().runCommand("clear @p");
            world.getServer().runCommand("gamemode survival @p");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitTicks(2);
            context.runOnClient(client -> {
                var text = titleText(client);
                check(text != null && (int)field(text, "y") == client.getWindow().getGuiScaledHeight() - 59,
                        "Survival title did not use selected item position");
                ClientRadioSettings.setVolume(0);
            });
            context.waitFor(client -> RadioStreamClient.nowPlaying().title().isEmpty(), 20);
            context.runOnClient(client -> ClientRadioSettings.setVolume(100));
            context.waitFor(client -> TITLE.equals(RadioStreamClient.nowPlaying().title()), 20);
            context.runOnClient(client -> client.options.getSoundSourceOptionInstance(SoundSource.BLOCKS).set(0.0));
            context.waitFor(client -> RadioStreamClient.nowPlaying().title().isEmpty(), 20);
            context.runOnClient(client -> client.options.getSoundSourceOptionInstance(SoundSource.BLOCKS).set(1.0));
            context.waitFor(client -> TITLE.equals(RadioStreamClient.nowPlaying().title()), 20);
            context.runOnClient(client -> client.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0));
            context.waitFor(client -> RadioStreamClient.nowPlaying().title().isEmpty(), 20);
            context.runOnClient(client -> client.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.2));
            context.waitFor(client -> TITLE.equals(RadioStreamClient.nowPlaying().title()), 40);
            world.getServer().runCommand("tp @p 200 101 200");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitFor(client -> RadioStreamClient.nowPlaying().title().isEmpty(), 40);
            world.getServer().runCommand("tp @p 0.5 101 1.5");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitFor(client -> TITLE.equals(RadioStreamClient.nowPlaying().title()), 40);
            context.runOnClient(client -> RadioStreamClient.accept(new StationNowPlaying(station, "")));
            context.waitFor(client -> RadioStreamClient.nowPlaying().title().isEmpty(), 20);
            context.runOnClient(client -> RadioStreamClient.accept(new StationNowPlaying(station, TITLE)));
            context.waitFor(client -> TITLE.equals(RadioStreamClient.nowPlaying().title()), 20);
            context.runOnClient(client -> {
                String longTitle = "long title ".repeat(23);
                RadioStreamClient.accept(new StationNowPlaying(station, longTitle));
            });
            context.waitTicks(2);
            context.runOnClient(client -> {
                boolean found = false;
                for (var text : hudText(client)) {
                    String value = text(text);
                    if (value.startsWith("long title")) {
                        found = true;
                        check(client.font.width((FormattedCharSequence)field(text, "text")) <= client.getWindow().getGuiScaledWidth() - 20,
                                "Long title exceeded screen width");
                    }
                }
                check(found, "Long title was not rendered");
            });
            endpoint.revoke(lease);
            context.waitFor(client -> RadioStreamClient.nowPlaying().title().isEmpty(), 200);
            context.runOnClient(client -> {
                RadioStreamClient.stopStation(station);
                RadioStreamClient.accept(new StationNowPlaying(station, "Stale title"));
                RadioStreamClient.stop();
                check(RadioStreamClient.nowPlaying().title().isEmpty(), "Disconnect retained metadata");
            });
            transmitter.shutdownNow();
        } finally {
            context.runOnClient(client -> {
                RadioStreamClient.stop();
                ClientRadioSettings.setVolume(personalVolume);
                client.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(masterVolume);
                client.options.getSoundSourceOptionInstance(SoundSource.BLOCKS).set(blocksVolume);
            });
        }
        GameTestCompletion.passed(getClass());
    }

    private static List<GuiTextRenderState> hudText(Minecraft client) {
        var state = new GuiRenderState();
        var graphics = new GuiGraphicsExtractor(client, state, 0, 0);
        client.gui.extractRenderState(graphics, DeltaTracker.ZERO);
        var text = new ArrayList<GuiTextRenderState>();
        state.forEachText(text::add);
        return text;
    }

    private static GuiTextRenderState titleText(Minecraft client) {
        for (var text : hudText(client)) if (TITLE.equals(text(text))) return text;
        return null;
    }

    private static String text(GuiTextRenderState text) {
        var value = new StringBuilder();
        ((FormattedCharSequence)field(text, "text")).accept((index, style, codePoint) -> { value.appendCodePoint(codePoint); return true; });
        return value.toString();
    }

    private static RadioBootstrap bootstrap(MoqAudioServer endpoint, CapabilityRegistry capabilities, UUID lease, UUID station) {
        return new RadioBootstrap("127.0.0.1", endpoint.address().getPort(), endpoint.fingerprint(),
                capabilities.issue(lease, Instant.now().plusSeconds(30)), station, 0, 0, 0);
    }

    private static Object field(Object object, String name) {
        try {
            var field = object.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(object);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
