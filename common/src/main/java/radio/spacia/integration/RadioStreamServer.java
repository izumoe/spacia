package radio.spacia.integration;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import radio.spacia.media.OpusFrame;
import radio.spacia.protocol.RadioBootstrap;
import radio.spacia.protocol.RadioStop;
import radio.spacia.config.ServerRadioConfig;
import radio.spacia.server.ingest.IngestService;
import radio.spacia.server.ingest.SecureHttpStream;
import radio.spacia.transport.CapabilityRegistry;
import radio.spacia.transport.MoqAudioServer;

/** Shared media endpoint, also used by the operator development commands. */
public final class RadioStreamServer implements AutoCloseable {
    private static final Map<MinecraftServer, RadioStreamServer> SERVERS = new ConcurrentHashMap<>();
    private static final ThreadPoolExecutor CONTROL = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32), task -> {
                Thread thread = new Thread(task, "Spatial Radio control"); thread.setDaemon(true); return thread;
            });
    private static final ScheduledThreadPoolExecutor DEADLINES = new ScheduledThreadPoolExecutor(1, task -> {
        Thread thread = new Thread(task, "Spatial Radio deadlines"); thread.setDaemon(true); return thread;
    });
    static { DEADLINES.setRemoveOnCancelPolicy(true); }
    private final CapabilityRegistry capabilities;
    private final Map<UUID, RadioSubscription> radioSubscriptions = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> stations = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> requests = new ConcurrentHashMap<>();
    private final Map<UUID, IngestService.Playback> streams = new ConcurrentHashMap<>();
    private final Map<UUID, DebugPlayback> debugPlaybacks = new ConcurrentHashMap<>();
    private final Map<UUID, Long> retryAt = new ConcurrentHashMap<>();
    private final Map<UUID, ScheduledFuture<?>> expirations = new ConcurrentHashMap<>();
    private final IngestService ingest;
    private final ServerRadioConfig settings;
    private final InetSocketAddress bindAddress;
    private volatile MoqAudioServer relay;
    private volatile boolean closed;

    private RadioStreamServer(MinecraftServer server) {
        settings = ServerRadioConfig.load(server.getServerDirectory().resolve("config/spatial_radio-server.json"));
        ingest = new IngestService(settings.maxActiveStations());
        capabilities = new CapabilityRegistry(settings.maxTotalEmitters() + 128);
        boolean dedicated = server.isDedicatedServer();
        String bind = dedicated ? "0.0.0.0" : "127.0.0.1";
        bindAddress = new InetSocketAddress(bind, Integer.getInteger("spatialradio.port", dedicated ? server.getPort() : 0));
    }

    public static RadioStreamServer get(MinecraftServer server) {
        return SERVERS.computeIfAbsent(server, RadioStreamServer::new);
    }

    public ServerRadioConfig settings() { return settings; }

    public IngestService.Playback startStream(URI uri, Consumer<OpusFrame> output) { return ingest.start(uri, output); }

    /** Called on a control worker; the lease belongs to one radio/listener pair. */
    public synchronized RadioBootstrap subscribe(UUID lease, UUID station, double x, double y, double z, BooleanSupplier authorized) {
        if (closed) throw new IllegalStateException("Radio endpoint is closed");
        if (radioSubscriptions.putIfAbsent(lease, new RadioSubscription(station, authorized)) != null) throw new IllegalArgumentException("Duplicate radio lease");
        try {
            var endpoint = endpoint();
            byte[] token = capabilities.issue(lease, Instant.now().plusSeconds(299));
            return new RadioBootstrap(System.getProperty("spatialradio.host", ""), endpoint.address().getPort(),
                    endpoint.fingerprint(), token, station, x, y, z);
        } catch (RuntimeException error) {
            radioSubscriptions.remove(lease); capabilities.revoke(lease);
            throw error;
        }
    }

    public void unsubscribe(UUID lease) {
        radioSubscriptions.remove(lease); capabilities.revoke(lease);
        var current = relay;
        if (current != null) current.revoke(lease);
    }

    public void publish(UUID station, OpusFrame frame) {
        var current = relay;
        if (current != null && !closed) current.publish(station, frame);
    }

    private synchronized MoqAudioServer endpoint() {
        if (closed) throw new IllegalStateException("Radio endpoint is closed");
        if (relay == null) {
            var candidate = new MoqAudioServer(bindAddress, capabilities, this::authorized, settings.maxTotalEmitters() + 128);
            if (closed) { candidate.close(); throw new IllegalStateException("Radio endpoint is closed"); }
            relay = candidate;
        }
        return relay;
    }

    private boolean authorized(UUID session, UUID station) {
        var radio = radioSubscriptions.get(session);
        return radio != null && radio.station().equals(station) && radio.authorized().getAsBoolean()
                || station.equals(stations.get(session)) && station.equals(requests.get(session));
    }

    private record RadioSubscription(UUID station, BooleanSupplier authorized) {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, BiConsumer<ServerPlayer, CustomPacketPayload> send) {
        dispatcher.register(Commands.literal("spatialradio")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("stream").then(Commands.argument("url", StringArgumentType.greedyString()).executes(context -> {
                    var source = context.getSource();
                    ServerPlayer player = source.getPlayerOrException();
                    URI uri;
                    try { uri = URI.create(StringArgumentType.getString(context, "url")); SecureHttpStream.validateUri(uri); }
                    catch (IllegalArgumentException error) { source.sendFailure(Component.literal("Enter a valid public HTTP(S) MP3 or AAC stream URL.")); return 0; }
                    double x = player.getX(), y = player.getY(), z = player.getZ();
                    var level = player.level();
                    var service = SERVERS.computeIfAbsent(source.getServer(), RadioStreamServer::new);
                    UUID request = UUID.randomUUID();
                    service.requests.put(player.getUUID(), request);
                    try {
                        CONTROL.execute(() -> service.start(source, player, request, uri, x, y, z, level, send));
                        source.sendSuccess(() -> Component.literal("Starting spatial radio stream."), false);
                    } catch (RejectedExecutionException error) {
                        service.requests.remove(player.getUUID(), request);
                        source.sendFailure(Component.literal("Radio control queue is busy; try again shortly."));
                    }
                    return 1;
                })))
                .then(Commands.literal("streamstop").executes(context -> {
                    var source = context.getSource(); var player = source.getPlayerOrException();
                    disconnect(source.getServer(), player.getUUID());
                    send.accept(player, new RadioStop());
                    return 1;
                })));
    }

    private synchronized void start(CommandSourceStack source, ServerPlayer player, UUID station, URI uri, double x, double y, double z,
                       Object level, BiConsumer<ServerPlayer, CustomPacketPayload> send) {
        MinecraftServer server = source.getServer();
        UUID playerId = player.getUUID();
        try {
            if (closed || !station.equals(requests.get(playerId))) return;
            endpoint();
            stop(playerId);
            if (closed || !station.equals(requests.get(playerId))) return;
            stations.put(playerId, station);
            byte[] token = capabilities.issue(playerId, Instant.now().plusSeconds(299));
            var bootstrap = new RadioBootstrap(System.getProperty("spatialradio.host", ""), relay.address().getPort(),
                    relay.fingerprint(), token, station, x, y, z);
            debugPlaybacks.put(playerId, new DebugPlayback(bootstrap, level));
            long[] started = {0};
            var stream = startStream(uri, frame -> {
                if (started[0] == 0) started[0] = System.nanoTime();
                long due = started[0] + frame.sampleTime() * 1_000_000_000L / 48_000;
                long delay = due - System.nanoTime();
                if (delay > 0) LockSupport.parkNanos(delay);
                if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                var current = relay;
                if (current != null && station.equals(stations.get(playerId))) current.publish(station, frame);
            });
            streams.put(playerId, stream);
            expirations.put(playerId, DEADLINES.schedule(() -> {
                requests.remove(playerId, station);
                cleanup(() -> {
                    finish(playerId, station);
                    server.execute(() -> {
                        if (!closed && !requests.containsKey(playerId) && server.getPlayerList().getPlayer(playerId) == player) send.accept(player, new RadioStop());
                    });
                });
            }, 299, TimeUnit.SECONDS));
            server.execute(() -> {
                if (!closed && station.equals(requests.get(playerId)) && station.equals(stations.get(playerId)) && player.level() == level
                        && server.getPlayerList().getPlayer(playerId) == player) send.accept(player, bootstrap);
                else cleanup(() -> finish(playerId, station));
            });
            stream.completion().whenComplete((ignored, error) -> cleanup(() -> {
                if (!station.equals(stations.get(playerId))) return;
                finish(playerId, station);
                server.execute(() -> {
                    if (server.getPlayerList().getPlayer(playerId) != player || closed || requests.containsKey(playerId)) return;
                    if (error != null && !(error instanceof CancellationException)) source.sendFailure(Component.literal("Radio ingest stopped. Check that the URL serves a public MP3 or AAC stream."));
                    send.accept(player, new RadioStop());
                });
            }));
        } catch (RuntimeException error) {
            finish(playerId, station);
            server.execute(() -> {
                if (server.getPlayerList().getPlayer(playerId) == player && !closed && !requests.containsKey(playerId)) {
                    source.sendFailure(Component.literal("Radio could not start. Check the UDP port and server resource limits."));
                    send.accept(player, new RadioStop());
                }
            });
        }
    }

    /** The development stream keeps its original position and expiry during media recovery. */
    public static boolean retry(ServerPlayer player, UUID station, BiConsumer<ServerPlayer, CustomPacketPayload> send) {
        var service = SERVERS.get(player.level().getServer());
        if (service == null || service.closed || !station.equals(service.stations.get(player.getUUID()))
                || !station.equals(service.requests.get(player.getUUID()))) return false;
        var playback = service.debugPlaybacks.get(player.getUUID());
        if (playback == null || playback.level() != player.level()) return true;
        long now = System.nanoTime();
        if (now < service.retryAt.getOrDefault(player.getUUID(), 0L)) return true;
        service.retryAt.put(player.getUUID(), now + TimeUnit.SECONDS.toNanos(1));
        MinecraftServer server = player.level().getServer();
        try { CONTROL.execute(() -> service.refresh(server, player, playback, send)); }
        catch (RejectedExecutionException busy) { }
        return true;
    }

    private synchronized void refresh(MinecraftServer server, ServerPlayer player, DebugPlayback playback, BiConsumer<ServerPlayer, CustomPacketPayload> send) {
        UUID playerId = player.getUUID();
        var previous = playback.bootstrap();
        if (closed || debugPlaybacks.get(playerId) != playback || !previous.station().equals(requests.get(playerId))
                || !previous.station().equals(stations.get(playerId))) return;
        try {
            capabilities.revoke(playerId);
            endpoint().revoke(playerId);
            byte[] token = capabilities.issue(playerId, Instant.now().plusSeconds(299));
            var bootstrap = new RadioBootstrap(previous.host(), previous.port(), previous.fingerprint(), token,
                    previous.station(), previous.x(), previous.y(), previous.z());
            server.execute(() -> {
                if (!closed && debugPlaybacks.get(playerId) == playback && playback.level() == player.level()
                        && previous.station().equals(requests.get(playerId)) && previous.station().equals(stations.get(playerId))
                        && server.getPlayerList().getPlayer(playerId) == player) send.accept(player, bootstrap);
            });
        } catch (RuntimeException busy) { }
    }

    private record DebugPlayback(RadioBootstrap bootstrap, Object level) {}

    private synchronized void finish(UUID player, UUID station) {
        requests.remove(player, station);
        if (station.equals(stations.get(player))) stop(player);
    }

    public static void disconnect(MinecraftServer server, UUID player) {
        var service = SERVERS.get(server);
        if (service == null) return;
        // Revoke authorization before potentially queued resource disposal.
        service.requests.remove(player); service.capabilities.revoke(player);
        UUID station = service.stations.get(player);
        if (station != null) cleanup(() -> service.finish(player, station));
    }

    private synchronized void stop(UUID player) {
        stations.remove(player); debugPlaybacks.remove(player); retryAt.remove(player); capabilities.revoke(player);
        var current = relay; if (current != null) current.revoke(player);
        var expiry = expirations.remove(player); if (expiry != null) expiry.cancel(false);
        var stream = streams.remove(player); if (stream != null) stream.close();
    }

    private static void cleanup(Runnable action) {
        try { CONTROL.execute(action); }
        catch (RejectedExecutionException error) { ForkJoinPool.commonPool().execute(action); }
    }

    public static void stopAll(MinecraftServer server) {
        var service = SERVERS.remove(server);
        if (service != null) {
            service.closed = true; service.requests.clear(); service.stations.clear(); service.radioSubscriptions.clear();
            cleanup(service::close);
        }
    }

    @Override public synchronized void close() {
        closed = true;
        MoqAudioServer current = relay;
        relay = null;
        stations.clear(); requests.clear(); debugPlaybacks.clear(); retryAt.clear(); radioSubscriptions.clear();
        for (var expiry : expirations.values()) expiry.cancel(false);
        expirations.clear(); ingest.close(); streams.clear();
        if (current != null) current.close();
    }
}
