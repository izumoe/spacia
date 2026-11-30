package radio.spacia.client.radio;

import java.net.InetSocketAddress;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.chat.Component;
import radio.spacia.integration.client.RadioStreamClient;
import radio.spacia.protocol.RadioBootstrap;
import radio.spacia.protocol.RadioVoice;
import radio.spacia.protocol.StationPlayback;
import radio.spacia.transport.CapabilityRegistry;
import radio.spacia.transport.MoqAudioServer;

public final class RadioPlaybackLifecycleGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create();
             var endpoint = new MoqAudioServer(new InetSocketAddress("127.0.0.1", 0), new CapabilityRegistry(1), (lease, station) -> false, 1)) {
            var notified = new AtomicBoolean();
            String expected = Component.translatable("spatial_radio.error.station_unavailable").getString();
            var bootstrap = new RadioBootstrap("127.0.0.1", endpoint.address().getPort(), endpoint.fingerprint(), new byte[32], UUID.randomUUID(), 0, 0, 0);
            context.runOnClient(client -> {
                client.gui.hud.getChat().setVisibleMessageFilter(message -> {
                    if (message.content().getString().equals(expected)) notified.set(true);
                    return true;
                });
                RadioStreamClient.accept(new StationPlayback(bootstrap));
                RadioStreamClient.accept(new RadioVoice(UUID.randomUUID(), bootstrap.station(), 0, 0, 0, 100, -1));
            });
            try { context.waitFor(client -> notified.get(), 200); }
            finally {
                context.runOnClient(client -> {
                    RadioStreamClient.stop();
                    client.gui.hud.getChat().setVisibleMessageFilter(message -> true);
                });
            }
        }
        radio.spacia.GameTestCompletion.passed(getClass());
    }
}
