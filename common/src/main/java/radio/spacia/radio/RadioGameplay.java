package radio.spacia.radio;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import radio.spacia.integration.RadioStreamServer;
import radio.spacia.protocol.RadioConfigure;
import radio.spacia.protocol.RadioError;
import radio.spacia.protocol.RadioGain;
import radio.spacia.protocol.RadioPanel;
import radio.spacia.protocol.RadioVoice;
import radio.spacia.protocol.RadioVoiceStop;
import radio.spacia.protocol.StationDelete;
import radio.spacia.protocol.StationSave;
import radio.spacia.server.ingest.IngestService;
import radio.spacia.station.Station;
import radio.spacia.station.StationCatalog;

/** World-owned radios; world reads stay on the server thread and media work on its control worker. */
public final class RadioGameplay {
    private static final Map<MinecraftServer, RadioGameplay> SERVERS = new HashMap<>();
    private static BiConsumer<ServerPlayer, CustomPacketPayload> sender;
    private final MinecraftServer server;
    private final RadioStreamServer transport;
    private final Map<UUID, RadioBlockEntity> radios = new HashMap<>();
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), task -> {
                var thread = new Thread(task, "Spatial Radio stations"); thread.setDaemon(true); return thread;
            });
    private final AtomicBoolean queued = new AtomicBoolean();
    private final IngestService ingest = new IngestService(4);
    private final Map<RadioListeners.Key, Voice> voices = new HashMap<>();
    private final Map<UUID, Stream> streams = new HashMap<>();
    private final Map<UUID, Failure> failures = new HashMap<>();
    private volatile Map<RadioListeners.Key, Target> desired = Map.of();
    private volatile boolean closed;

    private RadioGameplay(MinecraftServer server) {
        this.server = server;
        transport = RadioStreamServer.get(server);
    }

    public static void initialize(BiConsumer<ServerPlayer, CustomPacketPayload> send) { sender = send; }

    private static RadioGameplay get(MinecraftServer server) {
        return SERVERS.computeIfAbsent(server, RadioGameplay::new);
    }

    public static void add(RadioBlockEntity radio) {
        if (radio.getLevel() instanceof ServerLevel level) {
            var service = get(level.getServer());
            var existing = service.radios.get(radio.id());
            while (existing != null && existing != radio && !existing.isRemoved()) {
                radio.regenerateIdentity(); existing = service.radios.get(radio.id());
            }
            service.radios.put(radio.id(), radio);
        }
    }

    public static void remove(RadioBlockEntity radio) {
        if (radio.getLevel() instanceof ServerLevel level) {
            var service = SERVERS.get(level.getServer());
            if (service != null) service.radios.remove(radio.id(), radio);
        }
    }

    public static void open(ServerPlayer player, RadioBlockEntity radio) {
        if (radio.getLevel() != player.level() || player.position().distanceToSqr(Vec3.atCenterOf(radio.getBlockPos())) > 64) return;
        radio.claim(player.getUUID());
        panel(player, radio, true);
    }

    public static void configure(ServerPlayer player, RadioConfigure request) {
        var radio = editable(player, request.pos(), request.radio());
        if (radio == null) return;
        if (request.station() != null && StationCatalog.get(player.level().getServer()).findSelectable(player.getUUID(), request.station()).isEmpty()) {
            message(player, radio.id(), "station_unavailable"); return;
        }
        try { radio.configure(player.getUUID(), request.station(), request.enabled(), request.volume()); }
        catch (IllegalArgumentException error) { message(player, radio.id(), "invalid_radio"); return; }
        panel(player, radio, false);
    }

    public static void save(ServerPlayer player, StationSave request) {
        var radio = editable(player, request.pos(), request.radio());
        if (radio == null) return;
        var catalog = StationCatalog.get(player.level().getServer());
        try {
            if (request.id() == null) {
                catalog.create(player.getUUID(), request.name(), request.url(), request.isPublic());
            } else catalog.update(player.getUUID(), request.id(), request.name(), request.url(), request.isPublic());
        } catch (SecurityException error) { message(player, radio.id(), "not_your_station"); return; }
        catch (IllegalStateException error) { message(player, radio.id(), "station_limit"); return; }
        catch (IllegalArgumentException error) { message(player, radio.id(), "invalid_station"); return; }
        get(player.level().getServer()).invalidateStations(catalog);
        panel(player, radio, false);
    }

    public static void delete(ServerPlayer player, StationDelete request) {
        var radio = editable(player, request.pos(), request.radio());
        if (radio == null) return;
        var catalog = StationCatalog.get(player.level().getServer());
        try { catalog.delete(player.getUUID(), request.id()); }
        catch (SecurityException error) { message(player, radio.id(), "not_your_station"); return; }
        catch (IllegalArgumentException error) { message(player, radio.id(), "station_unavailable"); return; }
        get(player.level().getServer()).invalidateStations(catalog);
        panel(player, radio, false);
    }

    private static RadioBlockEntity editable(ServerPlayer player, BlockPos pos, UUID id) {
        if (player.position().distanceToSqr(Vec3.atCenterOf(pos)) > 64 || !player.level().isLoaded(pos)
                || !(player.level().getBlockEntity(pos) instanceof RadioBlockEntity radio) || !radio.id().equals(id)) return null;
        if (!radio.canEdit(player.getUUID())) { message(player, radio.id(), "not_your_radio"); return null; }
        return radio;
    }

    private static void panel(ServerPlayer player, RadioBlockEntity radio, boolean open) {
        var catalog = StationCatalog.get(player.level().getServer());
        var stations = catalog.visibleTo(player.getUUID()).stream().map(station -> {
            boolean mine = station.owner().equals(player.getUUID());
            return new RadioPanel.StationInfo(station.id(), station.name(), mine ? station.url() : "", station.isPublic(), mine);
        }).toList();
        sender.accept(player, new RadioPanel(radio.getBlockPos(), radio.id(), radio.station(), radio.enabled(), radio.volume(),
                radio.canEdit(player.getUUID()), open, stations));
    }

    private static void message(ServerPlayer player, UUID radio, String key) {
        sender.accept(player, new RadioError(radio, key));
    }

    private void invalidateStations(StationCatalog catalog) {
        for (var radio : radios.values()) {
            if (radio.station() != null && (radio.owner() == null || catalog.findSelectable(radio.owner(), radio.station()).isEmpty())) radio.clearStation();
        }
    }

    public static void tick(MinecraftServer server) {
        var service = SERVERS.get(server);
        if (service == null || server.getTickCount() % 5 != 0) return;
        service.updateListeners();
    }

    private void updateListeners() {
        var catalog = StationCatalog.get(server);
        invalidateStations(catalog);
        var emitters = new ArrayList<RadioListeners.Emitter>();
        radios.values().removeIf(radio -> radio.isRemoved() || !(radio.getLevel() instanceof ServerLevel level)
                || !level.isLoaded(radio.getBlockPos()) || level.getBlockEntity(radio.getBlockPos()) != radio);
        for (var radio : radios.values()) {
            if (!radio.enabled() || radio.volume() == 0 || radio.station() == null) continue;
            var pos = radio.getBlockPos();
            emitters.add(new RadioListeners.Emitter(radio.id(), radio.station(), radio.getLevel().dimension().identifier(),
                    pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5, radio.volume()));
        }
        var listeners = server.getPlayerList().getPlayers().stream().map(player -> new RadioListeners.Listener(player.getUUID(),
                player.level().dimension().identifier(), player.getX(), player.getY(), player.getZ())).toList();
        var selected = RadioListeners.select(listeners, emitters, desired.keySet());
        var targets = new LinkedHashMap<RadioListeners.Key, Target>();
        selected.forEach((key, emitter) -> {
            var station = catalog.find(emitter.station()).orElseThrow();
            targets.put(key, new Target(server.getPlayerList().getPlayer(key.player()), emitter, station));
        });
        desired = Map.copyOf(targets);
        requestWork();
    }

    public static void disconnect(MinecraftServer server, UUID player) {
        var service = SERVERS.get(server);
        if (service == null) return;
        var remaining = new HashMap<>(service.desired);
        remaining.keySet().removeIf(key -> key.player().equals(player));
        service.desired = Map.copyOf(remaining);
        service.requestWork();
    }

    public static void stop(MinecraftServer server) {
        var service = SERVERS.remove(server);
        if (service == null) return;
        service.closed = true; service.desired = Map.of(); service.radios.clear(); service.requestWork();
    }

    private void requestWork() {
        if (queued.compareAndSet(false, true)) worker.execute(this::drain);
    }

    private void drain() {
        Map<RadioListeners.Key, Target> observed = null;
        try {
            do {
                observed = desired;
                if (closed) {
                    voices.forEach(this::stopVoice); voices.clear();
                    ingest.close(); streams.clear(); failures.clear(); worker.shutdown();
                    return;
                }
                reconcile(observed);
            } while (observed != desired);
        } finally {
            queued.set(false);
            if (!worker.isShutdown() && (closed || observed != desired)) requestWork();
        }
    }

    private void reconcile(Map<RadioListeners.Key, Target> targets) {
        long now = System.nanoTime();
        for (var iterator = voices.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next();
            var stream = streams.get(entry.getValue().target.station().id());
            if (!sameStream(entry.getValue().target, targets.get(entry.getKey())) || now >= entry.getValue().renewAt
                    || stream == null || stream.playback.completion().isDone()) {
                stopVoice(entry.getKey(), entry.getValue()); iterator.remove();
            }
        }
        var needed = new HashMap<UUID, Station>();
        targets.values().forEach(target -> needed.put(target.station().id(), target.station()));
        failures.entrySet().removeIf(entry -> !needed.containsKey(entry.getKey()) || !entry.getValue().url.equals(needed.get(entry.getKey()).url()));
        for (var iterator = streams.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next(); var stream = entry.getValue(); var station = needed.get(entry.getKey());
            if (station != null) stream.lastUsed = now;
            if (station != null && !stream.url.equals(station.url()) || station == null && now - stream.lastUsed >= TimeUnit.SECONDS.toNanos(10)) {
                stream.playback.close(); iterator.remove();
            } else if (stream.playback.completion().isDone()) {
                stream.playback.close(); iterator.remove();
                if (station != null) failed(station, now, targets);
            } else if (stream.receivedAudio) failures.remove(entry.getKey());
        }
        for (var station : needed.values()) {
            var failure = failures.get(station.id());
            if (streams.containsKey(station.id()) || failure != null && (failure.attempts >= 5 || now < failure.retryAt)) continue;
            if (streams.size() == 4) {
                var idle = streams.entrySet().stream().filter(entry -> !needed.containsKey(entry.getKey()))
                        .min(java.util.Comparator.comparingLong(entry -> entry.getValue().lastUsed)).orElse(null);
                if (idle != null) { idle.getValue().playback.close(); streams.remove(idle.getKey()); }
            }
            try { streams.put(station.id(), start(station, now)); }
            catch (RuntimeException error) { failed(station, now, targets); }
        }
        for (var entry : targets.entrySet()) {
            var key = entry.getKey(); var target = entry.getValue(); var stream = streams.get(target.station().id());
            if (closed || stream == null || stream.playback.completion().isDone() || !sameStream(target, desired.get(key))) continue;
            var voice = voices.get(key);
            if (voice == null) {
                UUID lease = UUID.randomUUID();
                try {
                    var emitter = target.emitter();
                    var bootstrap = transport.subscribe(lease, target.station().id(), emitter.x(), emitter.y(), emitter.z(),
                            () -> !closed && sameStream(target, desired.get(key)));
                    voice = new Voice(target, lease, now + TimeUnit.SECONDS.toNanos(270));
                    voices.put(key, voice);
                    Voice started = voice;
                    server.execute(() -> {
                        var current = desired.get(key);
                        if (!closed && started.active && sameStream(target, current) && server.getPlayerList().getPlayer(key.player()) == target.player()) {
                            sender.accept(target.player(), new RadioVoice(bootstrap, key.radio(), current.emitter().volume()));
                        }
                    });
                } catch (RuntimeException error) {
                    transport.unsubscribe(lease); failed(target.station(), now, targets);
                    stream.playback.close(); streams.remove(target.station().id());
                }
            } else if (voice.target.emitter().volume() != target.emitter().volume()) {
                voice.target = target;
                server.execute(() -> {
                    var current = desired.get(key);
                    if (!closed && current != null && sameStream(target, current) && server.getPlayerList().getPlayer(key.player()) == target.player()) {
                        sender.accept(target.player(), new RadioGain(key.radio(), current.emitter().volume()));
                    }
                });
            }
        }
    }

    private Stream start(Station station, long now) {
        var stream = new Stream(station.url(), now);
        long[] started = {0};
        stream.playback = ingest.start(URI.create(station.url()), frame -> {
            if (started[0] == 0) started[0] = System.nanoTime();
            long due = started[0] + frame.sampleTime() * 1_000_000_000L / 48000;
            long delay = due - System.nanoTime();
            if (delay > 0) LockSupport.parkNanos(delay);
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            stream.receivedAudio = true;
            transport.publish(station.id(), frame);
        });
        return stream;
    }

    private void failed(Station station, long now, Map<RadioListeners.Key, Target> targets) {
        Failure previous = failures.get(station.id());
        int attempts = previous == null ? 1 : previous.attempts + 1;
        failures.put(station.id(), new Failure(station.url(), attempts, now + TimeUnit.SECONDS.toNanos(Math.min(30, 1L << attempts))));
        if (previous == null) {
            var listeners = targets.values().stream().filter(target -> target.station().id().equals(station.id())).map(Target::player).distinct().toList();
            server.execute(() -> listeners.forEach(player -> {
                if (!closed && server.getPlayerList().getPlayer(player.getUUID()) == player) player.sendSystemMessage(Component.translatable("spatial_radio.error.station_unavailable"));
            }));
        }
    }

    private void stopVoice(RadioListeners.Key key, Voice voice) {
        voice.active = false; transport.unsubscribe(voice.lease);
        if (!closed) server.execute(() -> {
            if (server.getPlayerList().getPlayer(key.player()) == voice.target.player()) sender.accept(voice.target.player(), new RadioVoiceStop(key.radio()));
        });
    }

    private static boolean sameStream(Target first, Target second) {
        return first != null && second != null && first.player() == second.player()
                && first.station().id().equals(second.station().id()) && first.station().url().equals(second.station().url())
                && first.emitter().dimension().equals(second.emitter().dimension())
                && first.emitter().x() == second.emitter().x() && first.emitter().y() == second.emitter().y() && first.emitter().z() == second.emitter().z();
    }

    private record Target(ServerPlayer player, RadioListeners.Emitter emitter, Station station) {}
    private record Failure(String url, int attempts, long retryAt) {}
    private static final class Stream {
        final String url;
        long lastUsed;
        IngestService.Playback playback;
        volatile boolean receivedAudio;
        Stream(String url, long now) { this.url = url; lastUsed = now; }
    }
    private static final class Voice {
        Target target;
        final UUID lease;
        final long renewAt;
        volatile boolean active = true;
        Voice(Target target, UUID lease, long renewAt) { this.target = target; this.lease = lease; this.renewAt = renewAt; }
    }
}
