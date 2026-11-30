package radio.spacia.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import radio.spacia.SpatialRadio;
import radio.spacia.integration.RadioStreamServer;
import radio.spacia.protocol.RadioBootstrap;
import radio.spacia.protocol.RadioStop;

public final class SpatialRadioFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        SpatialRadio.initialize();
        PayloadTypeRegistry.clientboundPlay().register(RadioBootstrap.TYPE, RadioBootstrap.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(RadioStop.TYPE, RadioStop.CODEC);
        CommandRegistrationCallback.EVENT.register((dispatcher, context, environment) -> RadioStreamServer.register(dispatcher,
                (player, payload) -> {
                    if (ServerPlayNetworking.canSend(player, payload.type())) ServerPlayNetworking.send(player, payload);
                }));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> RadioStreamServer.disconnect(server, handler.player.getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(RadioStreamServer::stopAll);
    }
}
