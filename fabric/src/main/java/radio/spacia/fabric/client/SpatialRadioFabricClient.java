package radio.spacia.fabric.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import radio.spacia.integration.client.RadioStreamClient;
import radio.spacia.protocol.*;
import radio.spacia.client.radio.RadioScreen;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import radio.spacia.client.audio.AudioCommands;
import net.fabricmc.fabric.api.client.rendering.v1.BlockColorRegistry;
import radio.spacia.client.radio.SpeakerGrilleColors;
import radio.spacia.radio.RadioContent;

public final class SpatialRadioFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        radio.spacia.client.audio.ClientRadioSettings.initialize(net.minecraft.client.Minecraft.getInstance().gameDirectory.toPath().resolve("config/spatial_radio-client.json"));
        BlockColorRegistry.register(SpeakerGrilleColors.SOURCES, RadioContent.RADIO, RadioContent.MULTIROOM,
                RadioContent.BOOKSHELF, RadioContent.FLOORSTANDING, RadioContent.WALL, RadioContent.HIFI);
        RadioScreen.initialize(ClientPlayNetworking::send);
        RadioStreamClient.initialize(ClientPlayNetworking::send);
        ClientPlayNetworking.registerGlobalReceiver(RadioBootstrap.TYPE, (payload, context) -> context.client().execute(() -> RadioStreamClient.accept(payload)));
        ClientPlayNetworking.registerGlobalReceiver(RadioStop.TYPE, (payload, context) -> context.client().execute(RadioStreamClient::stopDebug));
        ClientPlayNetworking.registerGlobalReceiver(RadioAudioSettings.TYPE, (payload, context) -> context.client().execute(() -> RadioStreamClient.accept(payload)));
        ClientPlayNetworking.registerGlobalReceiver(StationStatus.TYPE, (payload, context) -> context.client().execute(() -> RadioStreamClient.accept(payload)));
        ClientPlayNetworking.registerGlobalReceiver(StationNowPlaying.TYPE, (payload, context) -> context.client().execute(() -> RadioStreamClient.accept(payload)));
        ClientPlayNetworking.registerGlobalReceiver(RadioPanel.TYPE, (payload, context) -> context.client().execute(() -> RadioScreen.accept(payload)));
        ClientPlayNetworking.registerGlobalReceiver(RadioError.TYPE, (payload, context) -> context.client().execute(() -> RadioScreen.error(payload)));
        ClientPlayNetworking.registerGlobalReceiver(RadioVoice.TYPE, (payload, context) -> context.client().execute(() -> RadioStreamClient.accept(payload)));
        ClientPlayNetworking.registerGlobalReceiver(RadioVoiceStop.TYPE, (payload, context) -> context.client().execute(() -> RadioStreamClient.stop(payload.radio())));
        ClientPlayNetworking.registerGlobalReceiver(RadioGain.TYPE, (payload, context) -> context.client().execute(() -> RadioStreamClient.gain(payload)));
        ClientPlayNetworking.registerGlobalReceiver(StationPlayback.TYPE, (payload, context) -> context.client().execute(() -> RadioStreamClient.accept(payload)));
        ClientPlayNetworking.registerGlobalReceiver(StationSilence.TYPE, (payload, context) -> context.client().execute(() -> RadioStreamClient.stopStation(payload.station())));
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
