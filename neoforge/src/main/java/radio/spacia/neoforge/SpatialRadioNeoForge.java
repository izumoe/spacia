package radio.spacia.neoforge;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import radio.spacia.SpatialRadio;
import radio.spacia.integration.RadioStreamServer;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import radio.spacia.protocol.*;
import radio.spacia.radio.RadioContent;
import radio.spacia.radio.RadioGameplay;

@Mod("spatial_radio")
public final class SpatialRadioNeoForge {
    public SpatialRadioNeoForge(IEventBus bus) {
        SpatialRadio.initialize();
        RadioGameplay.initialize(SpatialRadioNeoForge::send);
        bus.addListener(SpatialRadioNeoForge::registerContent);
        bus.addListener(SpatialRadioNeoForge::creativeContents);
        bus.addListener(SpatialRadioNeoForge::registerPayloads);
        NeoForge.EVENT_BUS.addListener(SpatialRadioNeoForge::commands);
        NeoForge.EVENT_BUS.addListener(SpatialRadioNeoForge::disconnect);
        NeoForge.EVENT_BUS.addListener(SpatialRadioNeoForge::serverStopped);
        NeoForge.EVENT_BUS.addListener(SpatialRadioNeoForge::tick);
        NeoForge.EVENT_BUS.addListener(SpatialRadioNeoForge::serverStarting);
        NeoForge.EVENT_BUS.addListener(SpatialRadioNeoForge::joined);
    }

    private static void registerContent(RegisterEvent event) {
        event.register(Registries.BLOCK, RadioContent.ID, () -> RadioContent.RADIO);
        event.register(Registries.BLOCK, RadioContent.MULTIROOM_ID, () -> RadioContent.MULTIROOM);
        event.register(Registries.BLOCK, RadioContent.BOOKSHELF_ID, () -> RadioContent.BOOKSHELF);
        event.register(Registries.BLOCK, RadioContent.FLOORSTANDING_ID, () -> RadioContent.FLOORSTANDING);
        event.register(Registries.BLOCK, RadioContent.WALL_ID, () -> RadioContent.WALL);
        event.register(Registries.BLOCK, RadioContent.HIFI_ID, () -> RadioContent.HIFI);
        event.register(Registries.BLOCK, RadioContent.STAND_ID, () -> RadioContent.STAND);
        event.register(Registries.ITEM, RadioContent.ID, () -> RadioContent.RADIO_ITEM);
        event.register(Registries.ITEM, RadioContent.MULTIROOM_ID, () -> RadioContent.MULTIROOM_ITEM);
        event.register(Registries.ITEM, RadioContent.BOOKSHELF_ID, () -> RadioContent.BOOKSHELF_ITEM);
        event.register(Registries.ITEM, RadioContent.FLOORSTANDING_ID, () -> RadioContent.FLOORSTANDING_ITEM);
        event.register(Registries.ITEM, RadioContent.WALL_ID, () -> RadioContent.WALL_ITEM);
        event.register(Registries.ITEM, RadioContent.HIFI_ID, () -> RadioContent.HIFI_ITEM);
        event.register(Registries.ITEM, RadioContent.GRILLE_ID, () -> RadioContent.GRILLE_ITEM);
        event.register(Registries.ITEM, RadioContent.STAND_ID, () -> RadioContent.STAND_ITEM);
        event.register(Registries.BLOCK_ENTITY_TYPE, RadioContent.ID, () -> RadioContent.RADIO_ENTITY);
    }

    private static void creativeContents(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().identifier().equals(Identifier.withDefaultNamespace("functional_blocks"))) {
            event.accept(RadioContent.RADIO_ITEM); event.accept(RadioContent.MULTIROOM_ITEM);
            event.accept(RadioContent.BOOKSHELF_ITEM); event.accept(RadioContent.FLOORSTANDING_ITEM); event.accept(RadioContent.STAND_ITEM);
            event.accept(RadioContent.WALL_ITEM);
            event.accept(RadioContent.HIFI_ITEM); event.accept(RadioContent.GRILLE_ITEM);
        }
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToClient(RadioBootstrap.TYPE, RadioBootstrap.CODEC);
        registrar.playToClient(RadioStop.TYPE, RadioStop.CODEC);
        registrar.playToClient(RadioPanel.TYPE, RadioPanel.CODEC);
        registrar.playToClient(RadioAudioSettings.TYPE, RadioAudioSettings.CODEC);
        registrar.playToClient(StationStatus.TYPE, StationStatus.CODEC);
        registrar.playToClient(StationNowPlaying.TYPE, StationNowPlaying.CODEC);
        registrar.playToClient(RadioError.TYPE, RadioError.CODEC);
        registrar.playToClient(RadioVoice.TYPE, RadioVoice.CODEC);
        registrar.playToClient(RadioVoiceStop.TYPE, RadioVoiceStop.CODEC);
        registrar.playToClient(RadioGain.TYPE, RadioGain.CODEC);
        registrar.playToClient(StationPlayback.TYPE, StationPlayback.CODEC);
        registrar.playToClient(StationSilence.TYPE, StationSilence.CODEC);
        registrar.playToServer(RadioRedstoneConfigure.TYPE, RadioRedstoneConfigure.CODEC, (payload, context) -> RadioGameplay.redstone((ServerPlayer)context.player(), payload));
        registrar.playToServer(RadioConfigure.TYPE, RadioConfigure.CODEC, (payload, context) -> RadioGameplay.configure((ServerPlayer)context.player(), payload));
        registrar.playToServer(RadioChannelConfigure.TYPE, RadioChannelConfigure.CODEC, (payload, context) -> RadioGameplay.channel((ServerPlayer)context.player(), payload));
        registrar.playToServer(RadioTiltConfigure.TYPE, RadioTiltConfigure.CODEC, (payload, context) -> RadioGameplay.tilt((ServerPlayer)context.player(), payload));
        registrar.playToServer(StationSave.TYPE, StationSave.CODEC, (payload, context) -> RadioGameplay.save((ServerPlayer)context.player(), payload));
        registrar.playToServer(StationDelete.TYPE, StationDelete.CODEC, (payload, context) -> RadioGameplay.delete((ServerPlayer)context.player(), payload));
        registrar.playToServer(RadioLink.TYPE, RadioLink.CODEC, (payload, context) -> RadioGameplay.link((ServerPlayer)context.player(), payload));
        registrar.playToServer(GroupSave.TYPE, GroupSave.CODEC, (payload, context) -> RadioGameplay.saveGroup((ServerPlayer)context.player(), payload));
        registrar.playToServer(GroupDelete.TYPE, GroupDelete.CODEC, (payload, context) -> RadioGameplay.deleteGroup((ServerPlayer)context.player(), payload));
        registrar.playToServer(StationRetry.TYPE, StationRetry.CODEC, (payload, context) -> RadioGameplay.retry((ServerPlayer)context.player(), payload));
    }
    private static void commands(RegisterCommandsEvent event) {
        RadioStreamServer.register(event.getDispatcher(), SpatialRadioNeoForge::send);
    }
    private static void serverStarting(net.neoforged.neoforge.event.server.ServerStartingEvent event) { RadioGameplay.start(event.getServer()); }
    private static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) RadioGameplay.joined(player);
    }
    private static void disconnect(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
            RadioGameplay.disconnect(player.level().getServer(), player.getUUID());
            RadioStreamServer.disconnect(player.level().getServer(), player.getUUID());
        }
    }
    private static void serverStopped(ServerStoppedEvent event) {
        RadioGameplay.stop(event.getServer()); RadioStreamServer.stopAll(event.getServer());
    }
    private static void tick(ServerTickEvent.Post event) { RadioGameplay.tick(event.getServer()); }
    private static void send(ServerPlayer player, CustomPacketPayload payload) {
        if (player.connection.hasChannel(payload.type())) PacketDistributor.sendToPlayer(player, payload);
    }
}
