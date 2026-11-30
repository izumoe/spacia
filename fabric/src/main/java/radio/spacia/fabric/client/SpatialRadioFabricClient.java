package radio.spacia.fabric.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import radio.spacia.integration.client.RadioStreamClient;
import radio.spacia.protocol.RadioBootstrap;
import radio.spacia.protocol.RadioStop;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import radio.spacia.client.audio.AudioCommands;

public final class SpatialRadioFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(RadioBootstrap.TYPE, (payload, context) -> context.client().execute(() -> RadioStreamClient.accept(payload)));
        ClientPlayNetworking.registerGlobalReceiver(RadioStop.TYPE, (payload, context) -> context.client().execute(RadioStreamClient::stop));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            RadioStreamClient.stop();
            radio.spacia.client.audio.SpatialAudio.stopTestTone();
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            RadioStreamClient.tick();
            radio.spacia.client.audio.SpatialAudio.tick();
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(AudioCommands.root()));
    }
}
