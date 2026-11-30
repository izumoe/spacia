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
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import radio.spacia.integration.RadioStreamServer;
import radio.spacia.config.ServerRadioConfig;
import radio.spacia.protocol.RadioAudioSettings;
import radio.spacia.protocol.RadioRedstoneConfigure;
import radio.spacia.protocol.PlaybackStatus;
import radio.spacia.protocol.StationStatus;
import radio.spacia.protocol.StationNowPlaying;
import radio.spacia.protocol.RadioConfigure;
import radio.spacia.protocol.RadioChannelConfigure;
import radio.spacia.protocol.RadioTiltConfigure;
import radio.spacia.protocol.RadioError;
import radio.spacia.protocol.RadioGain;
import radio.spacia.protocol.RadioPanel;
import radio.spacia.protocol.RadioVoice;
import radio.spacia.protocol.RadioVoiceStop;
import radio.spacia.protocol.StationDelete;
import radio.spacia.protocol.StationSave;
import radio.spacia.protocol.RadioLink;
import radio.spacia.protocol.GroupSave;
import radio.spacia.protocol.GroupDelete;
import radio.spacia.protocol.StationPlayback;
import radio.spacia.protocol.StationSilence;
import radio.spacia.protocol.StationRetry;
import radio.spacia.server.ingest.IngestService;
import radio.spacia.station.Station;
import radio.spacia.station.StationCatalog;
import radio.spacia.station.SpeakerGroups;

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
    private final ServerRadioConfig settings;
    private final Map<RadioListeners.Key, Target> voices = new HashMap<>();
    private final Map<SubscriptionKey, StationConnection> connections = new HashMap<>();
    private final Map<UUID, Stream> streams = new HashMap<>();
    private final Map<UUID, Failure> failures = new HashMap<>();
    private final Map<SubscriptionKey, ReportedStatus> statuses = new HashMap<>();
    private final Map<SubscriptionKey, Demand> retries = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<SubscriptionKey, Long> retryAt = new HashMap<>();
    private volatile Plan plan = Plan.EMPTY;
    private volatile boolean closed;

    private RadioGameplay(MinecraftServer server) {
        this.server = server;
        transport = RadioStreamServer.get(server);
        settings = transport.settings();
    }

    public static void initialize(BiConsumer<ServerPlayer, CustomPacketPayload> send) { sender = send; }

    public static void start(MinecraftServer server) { get(server); }

    public static void joined(ServerPlayer player) {
        var settings = get(player.level().getServer()).settings;
        sender.accept(player, new RadioAudioSettings(settings.audibleRange(), Math.min(settings.maxActiveStations(), settings.maxStationsPerPlayer())));
    }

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
        get(player.level().getServer()).invalidateStations(StationCatalog.get(player.level().getServer()));
        panel(player, radio, true);
    }

    public static void configure(ServerPlayer player, RadioConfigure request) {
        var radio = editable(player, request.pos(), request.radio());
        if (radio == null) return;
        if (request.station() != null && StationCatalog.get(player.level().getServer()).findSelectable(player.getUUID(), request.station()).isEmpty()) {
            message(player, radio.id(), "station_unavailable"); return;
        }
        try {
            if (radio.group() != null) {
                var groups = SpeakerGroups.get(player.level().getServer());
                if (groups.find(player.getUUID(), radio.group()).isEmpty()) radio.link(player.getUUID(), null);
                else {
                    groups.configure(player.getUUID(), radio.group(), request.station(), request.enabled());
                    get(player.level().getServer()).refreshGroups();
                }
            }
            radio.configure(player.getUUID(), request.station(), request.enabled(), request.volume());
        }
        catch (IllegalArgumentException error) { message(player, radio.id(), "invalid_radio"); return; }
        panel(player, radio, false);
    }

    public static void channel(ServerPlayer player, RadioChannelConfigure request) {
        var radio = editable(player, request.pos(), request.radio());
        if (radio == null) return;
        radio.channel(player.getUUID(), request.channel());
        panel(player, radio, false);
    }

    public static void tilt(ServerPlayer player, RadioTiltConfigure request) {
        var radio = editable(player, request.pos(), request.radio());
        if (radio == null || !radio.getBlockState().hasProperty(WallSpeakerBlock.TILT)) return;
        player.level().setBlock(request.pos(), radio.getBlockState().setValue(WallSpeakerBlock.TILT, request.tilt() + 2), 3);
        panel(player, radio, false);
    }

    public static void redstone(ServerPlayer player, RadioRedstoneConfigure request) {
        var radio = editable(player, request.pos(), request.radio());
        if (radio == null) return;
        radio.redstone(player.getUUID(), request.redstone());
        panel(player, radio, false);
    }

    private static int tilt(RadioBlockEntity radio) {
        var state = radio.getBlockState();
        return state.hasProperty(WallSpeakerBlock.TILT) ? WallSpeakerBlock.tilt(state) : 0;
    }

    public static void link(ServerPlayer player, RadioLink request) {
        var radio = editable(player, request.pos(), request.radio());
        if (radio == null) return;
        if (request.group() != null && SpeakerGroups.get(player.level().getServer()).find(player.getUUID(), request.group()).isEmpty()) {
            message(player, radio.id(), "group_unavailable"); return;
        }
        radio.link(player.getUUID(), request.group());
        get(player.level().getServer()).refreshGroups();
        panel(player, radio, false);
    }

    public static void saveGroup(ServerPlayer player, GroupSave request) {
        var radio = editable(player, request.pos(), request.radio());
        if (radio == null) return;
        var groups = SpeakerGroups.get(player.level().getServer());
        try {
            if (request.id() == null) {
                var group = groups.create(player.getUUID(), request.name(), radio.station(), radio.enabled());
                radio.link(player.getUUID(), group.id());
            } else groups.rename(player.getUUID(), request.id(), request.name());
        } catch (SecurityException error) { message(player, radio.id(), "not_your_group"); return; }
        catch (IllegalStateException error) { message(player, radio.id(), "group_limit"); return; }
        catch (IllegalArgumentException error) { message(player, radio.id(), "invalid_group"); return; }
        get(player.level().getServer()).refreshGroups();
        panel(player, radio, false);
    }

    public static void deleteGroup(ServerPlayer player, GroupDelete request) {
        var radio = editable(player, request.pos(), request.radio());
        if (radio == null) return;
        try { SpeakerGroups.get(player.level().getServer()).delete(player.getUUID(), request.id()); }
        catch (SecurityException error) { message(player, radio.id(), "not_your_group"); return; }
        catch (IllegalArgumentException error) { message(player, radio.id(), "group_unavailable"); return; }
        get(player.level().getServer()).refreshGroups();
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
                radio.canEdit(player.getUUID()), open, stations, radio.group(), SpeakerGroups.get(player.level().getServer())
                .ownedBy(player.getUUID()).stream().map(group -> new RadioPanel.GroupInfo(group.id(), group.name())).toList(), radio.channel(), tilt(radio), radio.redstone()));
    }

    private static void message(ServerPlayer player, UUID radio, String key) {
        sender.accept(player, new RadioError(radio, key));
    }

    private void invalidateStations(StationCatalog catalog) {
        refreshGroups();
        for (var radio : radios.values()) {
            if (!available(radio)) continue;
            if (radio.station() != null && (radio.owner() == null || catalog.findSelectable(radio.owner(), radio.station()).isEmpty())) radio.clearStation();
        }
    }

    private void refreshGroups() {
        var groups = SpeakerGroups.get(server);
        var stations = StationCatalog.get(server);
        for (var radio : radios.values()) {
            if (!available(radio) || radio.group() == null || radio.owner() == null) continue;
            var group = groups.find(radio.owner(), radio.group()).orElse(null);
            if (group == null) { radio.link(radio.owner(), null); continue; }
            if (group.station() != null && stations.findSelectable(group.owner(), group.station()).isEmpty()) {
                group = groups.configure(group.owner(), group.id(), null, false);
            }
            if (!java.util.Objects.equals(radio.station(), group.station()) || radio.enabled() != group.enabled()) {
                radio.configure(radio.owner(), group.station(), group.enabled(), radio.volume());
            }
        }
    }

    private static boolean available(RadioBlockEntity radio) {
        return !radio.isRemoved() && radio.getLevel() instanceof ServerLevel level
                && level.isLoaded(radio.getBlockPos()) && level.getBlockEntity(radio.getBlockPos()) == radio;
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
        radios.values().removeIf(RadioBlockEntity::isRemoved);
        for (var radio : radios.values()) {
            if (!available(radio) || !radio.updatePower() || radio.volume() == 0 || radio.station() == null) continue;
            var pos = radio.getBlockPos();
            var kind = ((RadioBlock)radio.getBlockState().getBlock()).kind();
            emitters.add(new RadioListeners.Emitter(radio.id(), radio.station(), radio.getLevel().dimension().identifier(),
                    pos.getX() + 0.5, pos.getY() + kind.sourceHeight(), pos.getZ() + 0.5, radio.volume()));
        }
        var listeners = server.getPlayerList().getPlayers().stream().map(player -> new RadioListeners.Listener(player.getUUID(),
                player.level().dimension().identifier(), player.getX(), player.getY(), player.getZ())).toList();
        var selected = RadioListeners.select(listeners, emitters, plan.voices().keySet(), settings);
        var targets = new LinkedHashMap<RadioListeners.Key, Target>();
        selected.forEach((key, emitter) -> {
            var station = catalog.find(emitter.station()).orElseThrow();
            var radio = radios.get(emitter.radio());
            int direction = ((RadioBlock)radio.getBlockState().getBlock()).kind().directional()
                    ? radio.getBlockState().getValue(BlockStateProperties.ROTATION_16) : -1;
            targets.put(key, new Target(server.getPlayerList().getPlayer(key.player()), emitter, station, direction, radio.channel(), tilt(radio)));
        });
        plan = Plan.of(targets);
        retryAt.keySet().removeIf(key -> !plan.stations().containsKey(key));
        requestWork();
    }

    /** Fresh capabilities are issued only for a station the player can currently hear. */
    public static void retry(ServerPlayer player, StationRetry request) {
        if (RadioStreamServer.retry(player, request.station(), sender)) return;
        var service = SERVERS.get(player.level().getServer());
        if (service == null || service.closed) return;
        var key = new SubscriptionKey(player.getUUID(), request.station());
        var demand = service.plan.stations().get(key);
        if (demand == null || demand.player() != player) return;
        long now = System.nanoTime();
        if (now < service.retryAt.getOrDefault(key, 0L)) return;
        service.updateListeners();
        demand = service.plan.stations().get(key);
        if (demand == null || demand.player() != player || !demand.dimension().equals(player.level().dimension().identifier())) return;
        service.retryAt.put(key, now + TimeUnit.SECONDS.toNanos(1));
        service.retries.put(key, demand);
        service.requestWork();
    }

    public static void disconnect(MinecraftServer server, UUID player) {
        var service = SERVERS.get(server);
        if (service == null) return;
        var remaining = new HashMap<>(service.plan.voices());
        remaining.keySet().removeIf(key -> key.player().equals(player));
        service.plan = Plan.of(remaining);
        service.requestWork();
    }

    public static void stop(MinecraftServer server) {
        var service = SERVERS.remove(server);
        if (service == null) return;
        service.closed = true; service.plan = Plan.EMPTY; service.radios.clear(); service.retryAt.clear(); service.retries.clear(); service.requestWork();
    }

    private void requestWork() {
        if (queued.compareAndSet(false, true)) worker.execute(this::drain);
    }

    private void drain() {
        Plan observed = null;
        try {
            do {
                observed = plan;
                if (closed) {
                    voices.forEach(this::stopVoice); voices.clear();
                    connections.forEach(this::stopConnection); connections.clear();
                    streams.values().forEach(stream -> stream.playback.close());
                    streams.clear(); failures.clear(); statuses.clear(); worker.shutdown();
                    return;
                }
                reconcile(observed);
            } while (observed != plan);
        } finally {
            queued.set(false);
            if (!worker.isShutdown() && (closed || observed != plan)) requestWork();
        }
    }

    private void reconcile(Plan wanted) {
        var targets = wanted.voices();
        retries.keySet().removeIf(key -> !wanted.stations().containsKey(key));
        long now = System.nanoTime();
        for (var iterator = voices.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next();
            if (!sameVoice(entry.getValue(), targets.get(entry.getKey()))) {
                stopVoice(entry.getKey(), entry.getValue()); iterator.remove();
            }
        }
        var needed = new HashMap<UUID, Station>();
        targets.values().forEach(target -> needed.put(target.station().id(), target.station()));
        failures.entrySet().removeIf(entry -> !needed.containsKey(entry.getKey()) || !entry.getValue().url.equals(needed.get(entry.getKey()).url()));
        for (var iterator = streams.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next(); var stream = entry.getValue(); var station = needed.get(entry.getKey());
            if (station != null) stream.lastUsed = now;
            if (station != null && !stream.url.equals(station.url()) || station == null && now - stream.lastUsed >= TimeUnit.SECONDS.toNanos(settings.idleGraceSeconds())) {
                stream.playback.close(); iterator.remove();
            } else if (stream.playback.completion().isDone()) {
                stream.playback.close(); iterator.remove();
                if (station != null) failed(station, now, targets);
            } else if (stream.receivedAudio) failures.remove(entry.getKey());
        }
        for (var station : needed.values()) {
            var failure = failures.get(station.id());
            if (streams.containsKey(station.id()) || failure != null && (failure.attempts >= 5 || now < failure.retryAt)) continue;
            if (streams.size() == settings.maxActiveStations()) {
                var idle = streams.entrySet().stream().filter(entry -> !needed.containsKey(entry.getKey()))
                        .min(java.util.Comparator.comparingLong(entry -> entry.getValue().lastUsed)).orElse(null);
                if (idle != null) { idle.getValue().playback.close(); streams.remove(idle.getKey()); }
            }
            try { streams.put(station.id(), start(station, now)); }
            catch (java.util.concurrent.RejectedExecutionException closingPreviousStream) { }
            catch (RuntimeException error) { failed(station, now, targets); }
        }
        for (var iterator = connections.entrySet().iterator(); iterator.hasNext();) {
            var entry = iterator.next(); var connection = entry.getValue();
            var stream = streams.get(entry.getKey().station());
            boolean retry = sameDemand(connection.demand, retries.remove(entry.getKey()));
            boolean stillWanted = sameDemand(connection.demand, wanted.stations().get(entry.getKey()));
            boolean streaming = stream != null && !stream.playback.completion().isDone();
            if (!stillWanted || now >= connection.renewAt || retry || !streaming) {
                stopConnection(entry.getKey(), connection, !stillWanted || !streaming); iterator.remove();
            }
        }
        for (var entry : wanted.stations().entrySet()) {
            var key = entry.getKey(); var demand = entry.getValue(); var stream = streams.get(key.station());
            if (closed || connections.containsKey(key) || stream == null || stream.playback.completion().isDone()
                    || !sameDemand(demand, plan.stations().get(key))) continue;
            retries.remove(key);
            UUID lease = UUID.randomUUID();
            try {
                var bootstrap = transport.subscribe(lease, key.station(), 0, 0, 0,
                        () -> !closed && sameDemand(demand, plan.stations().get(key)));
                var connection = new StationConnection(demand, lease, now + TimeUnit.SECONDS.toNanos(270));
                connections.put(key, connection);
                server.execute(() -> {
                    if (!closed && connection.active && sameDemand(demand, plan.stations().get(key))
                            && server.getPlayerList().getPlayer(key.player()) == demand.player()) {
                        sender.accept(demand.player(), new StationPlayback(bootstrap));
                    }
                });
            } catch (RuntimeException error) {
                transport.unsubscribe(lease); failed(demand.station(), now, targets);
                stream.playback.close(); streams.remove(key.station());
            }
        }
        for (var entry : targets.entrySet()) {
            var key = entry.getKey(); var target = entry.getValue();
            if (closed || !sameVoice(target, plan.voices().get(key))) continue;
            var voice = voices.get(key);
            if (voice == null) {
                voices.put(key, target);
                server.execute(() -> {
                    var current = plan.voices().get(key);
                    if (!closed && sameVoice(target, current) && server.getPlayerList().getPlayer(key.player()) == target.player()) {
                        var emitter = current.emitter();
                        sender.accept(target.player(), new RadioVoice(key.radio(), current.station().id(), emitter.x(), emitter.y(), emitter.z(), emitter.volume(), current.direction(), current.channel(), current.tilt()));
                    }
                });
            } else if (voice.emitter().volume() != target.emitter().volume()) {
                voices.put(key, target);
                server.execute(() -> {
                    var current = plan.voices().get(key);
                    if (!closed && sameVoice(target, current) && server.getPlayerList().getPlayer(key.player()) == target.player()) {
                        sender.accept(target.player(), new RadioGain(key.radio(), current.emitter().volume()));
                    }
                });
            }
        }
        statuses.keySet().removeIf(key -> !wanted.stations().containsKey(key));
        wanted.stations().forEach((key, demand) -> {
            var failure = failures.get(key.station());
            var stream = streams.get(key.station());
            PlaybackStatus status = stream != null ? (stream.receivedAudio ? PlaybackStatus.BUFFERING : PlaybackStatus.CONNECTING)
                    : failure == null ? PlaybackStatus.CONNECTING
                    : failure.attempts >= 5 ? PlaybackStatus.UNAVAILABLE : PlaybackStatus.RECONNECTING;
            var previous = statuses.get(key);
            if (previous == null || previous.player() != demand.player() || previous.status() != status) {
                statuses.put(key, new ReportedStatus(demand.player(), status));
                server.execute(() -> {
                    if (!closed && sameDemand(demand, plan.stations().get(key)) && server.getPlayerList().getPlayer(key.player()) == demand.player()) {
                        sender.accept(demand.player(), new StationStatus(key.station(), status));
                    }
                });
            }
        });
        for (var entry : connections.entrySet()) {
            var key = entry.getKey(); var connection = entry.getValue();
            var stream = streams.get(key.station());
            if (stream == null || stream.playback.completion().isDone()) continue;
            String title = stream.playback.title();
            if (stream.nowPlaying == null || !stream.nowPlaying.title().equals(title)) {
                stream.nowPlaying = new StationNowPlaying(key.station(), title);
            }
            var packet = stream.nowPlaying;
            if (connection.nowPlaying == packet) continue;
            server.execute(() -> {
                if (!closed && connection.active && connection.nowPlaying != packet
                        && sameDemand(connection.demand, plan.stations().get(key))
                        && server.getPlayerList().getPlayer(key.player()) == connection.demand.player()) {
                    sender.accept(connection.demand.player(), packet);
                    connection.nowPlaying = packet;
                }
            });
        }
    }

    private Stream start(Station station, long now) {
        var stream = new Stream(station.url(), now);
        long[] started = {0};
        stream.playback = transport.startStream(URI.create(station.url()), frame -> {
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

    private void stopVoice(RadioListeners.Key key, Target voice) {
        if (!closed) server.execute(() -> {
            if (server.getPlayerList().getPlayer(key.player()) == voice.player()) sender.accept(voice.player(), new RadioVoiceStop(key.radio()));
        });
    }

    private void stopConnection(SubscriptionKey key, StationConnection connection) { stopConnection(key, connection, true); }

    private void stopConnection(SubscriptionKey key, StationConnection connection, boolean silence) {
        connection.active = false; transport.unsubscribe(connection.lease);
        if (!closed && silence) server.execute(() -> {
            if (server.getPlayerList().getPlayer(key.player()) == connection.demand.player()) sender.accept(connection.demand.player(), new StationSilence(key.station()));
        });
    }

    private static boolean sameDemand(Demand first, Demand second) {
        return first != null && second != null && first.player() == second.player()
                && first.station().id().equals(second.station().id()) && first.station().url().equals(second.station().url())
                && first.dimension().equals(second.dimension());
    }

    private static boolean sameVoice(Target first, Target second) {
        return first != null && second != null && first.player() == second.player()
                && first.station().id().equals(second.station().id()) && first.station().url().equals(second.station().url())
                && first.emitter().dimension().equals(second.emitter().dimension())
                && first.emitter().x() == second.emitter().x() && first.emitter().y() == second.emitter().y() && first.emitter().z() == second.emitter().z()
                && first.direction() == second.direction() && first.channel() == second.channel() && first.tilt() == second.tilt();
    }

    private record Target(ServerPlayer player, RadioListeners.Emitter emitter, Station station, int direction, SpeakerChannel channel, int tilt) {}
    private record SubscriptionKey(UUID player, UUID station) {}
    private record Demand(ServerPlayer player, Station station, Identifier dimension) {}
    private record Plan(Map<RadioListeners.Key, Target> voices, Map<SubscriptionKey, Demand> stations) {
        static final Plan EMPTY = new Plan(Map.of(), Map.of());
        static Plan of(Map<RadioListeners.Key, Target> voices) {
            var stations = new HashMap<SubscriptionKey, Demand>();
            voices.forEach((key, target) -> stations.put(new SubscriptionKey(key.player(), target.station().id()),
                    new Demand(target.player(), target.station(), target.emitter().dimension())));
            return new Plan(Map.copyOf(voices), Map.copyOf(stations));
        }
    }
    private record Failure(String url, int attempts, long retryAt) {}
    private record ReportedStatus(ServerPlayer player, PlaybackStatus status) {}
    private static final class Stream {
        final String url;
        long lastUsed;
        IngestService.Playback playback;
        volatile boolean receivedAudio;
        StationNowPlaying nowPlaying;
        Stream(String url, long now) { this.url = url; lastUsed = now; }
    }
    private static final class StationConnection {
        final Demand demand;
        final UUID lease;
        final long renewAt;
        volatile boolean active = true;
        volatile StationNowPlaying nowPlaying;
        StationConnection(Demand demand, UUID lease, long renewAt) { this.demand = demand; this.lease = lease; this.renewAt = renewAt; }
    }
}
