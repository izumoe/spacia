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
        Registry.register(BuiltInRegistries.ITEM, RadioContent.ID, RadioContent.RADIO_ITEM);
        Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, RadioContent.ID, RadioContent.RADIO_ENTITY);
        CreativeModeTabEvents.modifyOutputEvent(ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("functional_blocks")))
                .register(entries -> entries.accept(RadioContent.RADIO_ITEM));
        RadioGameplay.initialize(SpatialRadioFabric::send);
        PayloadTypeRegistry.clientboundPlay().register(RadioBootstrap.TYPE, RadioBootstrap.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(RadioStop.TYPE, RadioStop.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(RadioPanel.TYPE, RadioPanel.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(RadioError.TYPE, RadioError.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(RadioVoice.TYPE, RadioVoice.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(RadioVoiceStop.TYPE, RadioVoiceStop.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(RadioGain.TYPE, RadioGain.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(RadioConfigure.TYPE, RadioConfigure.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(StationSave.TYPE, StationSave.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(StationDelete.TYPE, StationDelete.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(RadioConfigure.TYPE, (payload, context) ->
                context.server().execute(() -> RadioGameplay.configure(context.player(), payload)));
        ServerPlayNetworking.registerGlobalReceiver(StationSave.TYPE, (payload, context) ->
                context.server().execute(() -> RadioGameplay.save(context.player(), payload)));
        ServerPlayNetworking.registerGlobalReceiver(StationDelete.TYPE, (payload, context) ->
                context.server().execute(() -> RadioGameplay.delete(context.player(), payload)));
        CommandRegistrationCallback.EVENT.register((dispatcher, context, environment) -> RadioStreamServer.register(dispatcher, SpatialRadioFabric::send));
        ServerTickEvents.END_SERVER_TICK.register(RadioGameplay::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            RadioGameplay.disconnect(server, handler.player.getUUID());
            RadioStreamServer.disconnect(server, handler.player.getUUID());
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            RadioGameplay.stop(server); RadioStreamServer.stopAll(server);
        });
    }

    private static void send(ServerPlayer player, CustomPacketPayload payload) {
        if (ServerPlayNetworking.canSend(player, payload.type())) ServerPlayNetworking.send(player, payload);
    }
}
