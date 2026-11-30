package radio.spacia.neoforge.client;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import radio.spacia.client.audio.AudioCommands;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import radio.spacia.integration.client.RadioStreamClient;
import radio.spacia.protocol.*;
import radio.spacia.client.radio.RadioScreen;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import radio.spacia.client.radio.SpeakerGrilleColors;
import radio.spacia.radio.RadioContent;

@EventBusSubscriber(modid = "spatial_radio", value = Dist.CLIENT)
public final class SpatialRadioNeoForgeClient {
    @SubscribeEvent
    public static void registerColours(RegisterColorHandlersEvent.BlockTintSources event) {
        event.register(SpeakerGrilleColors.SOURCES, RadioContent.RADIO, RadioContent.MULTIROOM,
                RadioContent.BOOKSHELF, RadioContent.FLOORSTANDING, RadioContent.WALL, RadioContent.HIFI);
    }

    @SubscribeEvent
    public static void registerCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(AudioCommands.root());
    }

    @SubscribeEvent
    public static void registerPayloadHandlers(RegisterClientPayloadHandlersEvent event) {
        radio.spacia.client.audio.ClientRadioSettings.initialize(net.minecraft.client.Minecraft.getInstance().gameDirectory.toPath().resolve("config/spatial_radio-client.json"));
        RadioScreen.initialize(ClientPacketDistributor::sendToServer);
        RadioStreamClient.initialize(ClientPacketDistributor::sendToServer);
        event.register(RadioBootstrap.TYPE, (payload, context) -> RadioStreamClient.accept(payload));
        event.register(RadioStop.TYPE, (payload, context) -> RadioStreamClient.stopDebug());
        event.register(RadioAudioSettings.TYPE, (payload, context) -> RadioStreamClient.accept(payload));
        event.register(StationStatus.TYPE, (payload, context) -> RadioStreamClient.accept(payload));
        event.register(StationNowPlaying.TYPE, (payload, context) -> RadioStreamClient.accept(payload));
        event.register(RadioPanel.TYPE, (payload, context) -> RadioScreen.accept(payload));
        event.register(RadioError.TYPE, (payload, context) -> RadioScreen.error(payload));
        event.register(RadioVoice.TYPE, (payload, context) -> RadioStreamClient.accept(payload));
        event.register(RadioVoiceStop.TYPE, (payload, context) -> RadioStreamClient.stop(payload.radio()));
        event.register(RadioGain.TYPE, (payload, context) -> RadioStreamClient.gain(payload));
        event.register(StationPlayback.TYPE, (payload, context) -> RadioStreamClient.accept(payload));
        event.register(StationSilence.TYPE, (payload, context) -> RadioStreamClient.stopStation(payload.station()));
    }

    @SubscribeEvent
    public static void disconnect(ClientPlayerNetworkEvent.LoggingOut event) {
        RadioStreamClient.stop();
        radio.spacia.client.audio.SpatialAudio.stopTestTone();
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        RadioStreamClient.tick();
        radio.spacia.client.audio.SpatialAudio.tick();
    }

    private SpatialRadioNeoForgeClient() {}
}
