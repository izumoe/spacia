package radio.spacia;

import java.util.UUID;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;

/** Orders client assertions after server updates on Fabric's older game-test API. */
public final class GameTestNetwork implements ClientModInitializer {
    private static volatile Pending pending;

    @Override public void onInitializeClient() {
        PayloadTypeRegistry.clientboundPlay().register(Marker.TYPE, Marker.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(Marker.TYPE, (marker, context) -> context.client().execute(() -> {
            var waiting = pending;
            if (waiting != null && waiting.id.equals(marker.id())) waiting.received = true;
        }));
    }

    public static void waitForClientboundPackets(ClientGameTestContext context, TestServerContext server) {
        if (pending != null) throw new IllegalStateException("A game-test network wait is already pending");
        var waiting = new Pending();
        pending = waiting;
        try {
            UUID playerId = context.computeOnClient(client -> client.player.getUUID());
            // Block updates are batched until the server tick ends; send the marker after that flush.
            int tick = server.computeOnServer(MinecraftServer::getTickCount);
            for (int waited = 0; server.computeOnServer(game -> game.getTickCount() == tick); waited++) {
                if (waited == ClientGameTestContext.DEFAULT_TIMEOUT) throw new AssertionError("Server tick did not advance");
                context.waitTick();
            }
            server.runOnServer(game -> {
                var player = game.getPlayerList().getPlayer(playerId);
                if (player == null) throw new AssertionError("Game-test player disconnected before network synchronization");
                ServerPlayNetworking.send(player, new Marker(waiting.id));
            });
            context.waitFor(client -> {
                if (client.getConnection() == null) throw new AssertionError("Game-test client disconnected during network synchronization");
                return waiting.received;
            });
        } finally { pending = null; }
    }

    private static final class Pending {
        final UUID id = UUID.randomUUID();
        volatile boolean received;
    }

    private record Marker(UUID id) implements CustomPacketPayload {
        static final Type<Marker> TYPE = new Type<>(Identifier.fromNamespaceAndPath("spatial_radio_test", "sync"));
        static final StreamCodec<FriendlyByteBuf, Marker> CODEC = StreamCodec.of(
                (buffer, marker) -> buffer.writeUUID(marker.id()), buffer -> new Marker(buffer.readUUID()));
        @Override public Type<Marker> type() { return TYPE; }
    }
}
