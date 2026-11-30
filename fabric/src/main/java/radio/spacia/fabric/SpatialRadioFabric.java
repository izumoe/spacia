package radio.spacia.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import radio.spacia.SpatialRadio;
import radio.spacia.integration.RadioStreamServer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import radio.spacia.protocol.*;
import radio.spacia.radio.RadioContent;
import radio.spacia.radio.RadioGameplay;

public final class SpatialRadioFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        SpatialRadio.initialize();
        Registry.register(BuiltInRegistries.BLOCK, RadioContent.ID, RadioContent.RADIO);
        Registry.register(BuiltInRegistries.BLOCK, RadioContent.MULTIROOM_ID, RadioContent.MULTIROOM);
        Registry.register(BuiltInRegistries.BLOCK, RadioContent.BOOKSHELF_ID, RadioContent.BOOKSHELF);
        Registry.register(BuiltInRegistries.BLOCK, RadioContent.FLOORSTANDING_ID, RadioContent.FLOORSTANDING);
        Registry.register(BuiltInRegistries.BLOCK, RadioContent.WALL_ID, RadioContent.WALL);
        Registry.register(BuiltInRegistries.BLOCK, RadioContent.HIFI_ID, RadioContent.HIFI);
        Registry.register(BuiltInRegistries.BLOCK, RadioContent.STAND_ID, RadioContent.STAND);
        Registry.register(BuiltInRegistries.ITEM, RadioContent.ID, RadioContent.RADIO_ITEM);
        Registry.register(BuiltInRegistries.ITEM, RadioContent.MULTIROOM_ID, RadioContent.MULTIROOM_ITEM);
        Registry.register(BuiltInRegistries.ITEM, RadioContent.BOOKSHELF_ID, RadioContent.BOOKSHELF_ITEM);
        Registry.register(BuiltInRegistries.ITEM, RadioContent.FLOORSTANDING_ID, RadioContent.FLOORSTANDING_ITEM);
        Registry.register(BuiltInRegistries.ITEM, RadioContent.WALL_ID, RadioContent.WALL_ITEM);
        Registry.register(BuiltInRegistries.ITEM, RadioContent.HIFI_ID, RadioContent.HIFI_ITEM);
        Registry.register(BuiltInRegistries.ITEM, RadioContent.GRILLE_ID, RadioContent.GRILLE_ITEM);
        Registry.register(BuiltInRegistries.ITEM, RadioContent.STAND_ID, RadioContent.STAND_ITEM);
        Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, RadioContent.ID, RadioContent.RADIO_ENTITY);
        CreativeModeTabEvents.modifyOutputEvent(ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("functional_blocks")))
                .register(entries -> {
                    entries.accept(RadioContent.RADIO_ITEM); entries.accept(RadioContent.MULTIROOM_ITEM);
                    entries.accept(RadioContent.BOOKSHELF_ITEM); entries.accept(RadioContent.FLOORSTANDING_ITEM); entries.accept(RadioContent.STAND_ITEM);
                    entries.accept(RadioContent.WALL_ITEM);
                    entries.accept(RadioContent.HIFI_ITEM); entries.accept(RadioContent.GRILLE_ITEM);
                });
        RadioGameplay.initialize(SpatialRadioFabric::send);
        PayloadTypeRegistry.clientboundPlay().register(RadioBootstrap.TYPE, RadioBootstrap.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(RadioStop.TYPE, RadioStop.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(RadioPanel.TYPE, RadioPanel.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(RadioAudioSettings.TYPE, RadioAudioSettings.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(StationStatus.TYPE, StationStatus.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(StationNowPlaying.TYPE, StationNowPlaying.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(RadioError.TYPE, RadioError.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(RadioVoice.TYPE, RadioVoice.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(RadioVoiceStop.TYPE, RadioVoiceStop.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(RadioGain.TYPE, RadioGain.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(StationPlayback.TYPE, StationPlayback.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(StationSilence.TYPE, StationSilence.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(RadioConfigure.TYPE, RadioConfigure.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(RadioRedstoneConfigure.TYPE, RadioRedstoneConfigure.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(RadioChannelConfigure.TYPE, RadioChannelConfigure.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(RadioTiltConfigure.TYPE, RadioTiltConfigure.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(StationSave.TYPE, StationSave.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(StationDelete.TYPE, StationDelete.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(RadioLink.TYPE, RadioLink.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(GroupSave.TYPE, GroupSave.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(GroupDelete.TYPE, GroupDelete.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(StationRetry.TYPE, StationRetry.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(RadioRedstoneConfigure.TYPE, (payload, context) ->
                context.server().execute(() -> RadioGameplay.redstone(context.player(), payload)));
        ServerPlayNetworking.registerGlobalReceiver(RadioConfigure.TYPE, (payload, context) ->
                context.server().execute(() -> RadioGameplay.configure(context.player(), payload)));
        ServerPlayNetworking.registerGlobalReceiver(RadioChannelConfigure.TYPE, (payload, context) ->
                context.server().execute(() -> RadioGameplay.channel(context.player(), payload)));
        ServerPlayNetworking.registerGlobalReceiver(RadioTiltConfigure.TYPE, (payload, context) ->
                context.server().execute(() -> RadioGameplay.tilt(context.player(), payload)));
        ServerPlayNetworking.registerGlobalReceiver(StationSave.TYPE, (payload, context) ->
                context.server().execute(() -> RadioGameplay.save(context.player(), payload)));
        ServerPlayNetworking.registerGlobalReceiver(StationDelete.TYPE, (payload, context) ->
                context.server().execute(() -> RadioGameplay.delete(context.player(), payload)));
        ServerPlayNetworking.registerGlobalReceiver(RadioLink.TYPE, (payload, context) ->
                context.server().execute(() -> RadioGameplay.link(context.player(), payload)));
        ServerPlayNetworking.registerGlobalReceiver(GroupSave.TYPE, (payload, context) ->
                context.server().execute(() -> RadioGameplay.saveGroup(context.player(), payload)));
        ServerPlayNetworking.registerGlobalReceiver(GroupDelete.TYPE, (payload, context) ->
                context.server().execute(() -> RadioGameplay.deleteGroup(context.player(), payload)));
        ServerPlayNetworking.registerGlobalReceiver(StationRetry.TYPE, (payload, context) ->
                context.server().execute(() -> RadioGameplay.retry(context.player(), payload)));
        CommandRegistrationCallback.EVENT.register((dispatcher, context, environment) -> RadioStreamServer.register(dispatcher, SpatialRadioFabric::send));
        ServerTickEvents.END_SERVER_TICK.register(RadioGameplay::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            RadioGameplay.disconnect(server, handler.player.getUUID());
            RadioStreamServer.disconnect(server, handler.player.getUUID());
        });
        ServerLifecycleEvents.SERVER_STARTED.register(RadioGameplay::start);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> RadioGameplay.joined(handler.player));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            RadioGameplay.stop(server); RadioStreamServer.stopAll(server);
        });
    }

    private static void send(ServerPlayer player, CustomPacketPayload payload) {
        if (ServerPlayNetworking.canSend(player, payload.type())) ServerPlayNetworking.send(player, payload);
    }
}
