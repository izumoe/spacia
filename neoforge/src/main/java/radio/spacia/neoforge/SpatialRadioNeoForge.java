package radio.spacia.neoforge;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import radio.spacia.SpatialRadio;
import radio.spacia.integration.RadioStreamServer;
import radio.spacia.protocol.RadioBootstrap;
import radio.spacia.protocol.RadioStop;

@Mod("spatial_radio")
public final class SpatialRadioNeoForge {
    public SpatialRadioNeoForge(IEventBus bus) {
        SpatialRadio.initialize();
        bus.addListener(SpatialRadioNeoForge::registerPayloads);
        NeoForge.EVENT_BUS.addListener(SpatialRadioNeoForge::commands);
        NeoForge.EVENT_BUS.addListener(SpatialRadioNeoForge::disconnect);
        NeoForge.EVENT_BUS.addListener(SpatialRadioNeoForge::serverStopped);
    }

    private static void registerPayloads(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToClient(RadioBootstrap.TYPE, RadioBootstrap.CODEC);
        registrar.playToClient(RadioStop.TYPE, RadioStop.CODEC);
    }
    private static void commands(RegisterCommandsEvent event) {
        RadioStreamServer.register(event.getDispatcher(), (player, payload) -> {
            if (player.connection.hasChannel(payload.type())) PacketDistributor.sendToPlayer(player, payload);
        });
    }
    private static void disconnect(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
            RadioStreamServer.disconnect(player.level().getServer(), player.getUUID());
        }
    }
    private static void serverStopped(ServerStoppedEvent event) { RadioStreamServer.stopAll(event.getServer()); }
}
