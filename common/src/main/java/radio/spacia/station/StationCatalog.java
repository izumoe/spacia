package radio.spacia.station;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** World-owned station directory, accessed only on the server thread. */
public final class StationCatalog extends SavedData {
    private static final int MAX_STATIONS = 256;
    private static final int MAX_PER_OWNER = 32;
    private static final Comparator<Station> BY_NAME = Comparator.comparing(Station::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Station::id);
    public static final Codec<StationCatalog> CODEC = Station.CODEC.listOf().flatXmap(StationCatalog::read,
            catalog -> DataResult.success(catalog.stations.values().stream().sorted(BY_NAME).toList()));
    public static final SavedDataType<StationCatalog> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("spatial_radio", "stations"), StationCatalog::new, CODEC, null);
    private final Map<UUID, Station> stations = new HashMap<>();

    public static StationCatalog get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    public Station create(UUID owner, String name, String url, boolean isPublic) {
        Objects.requireNonNull(owner);
        if (stations.size() >= MAX_STATIONS || stations.values().stream().filter(station -> station.owner().equals(owner)).count() >= MAX_PER_OWNER) {
            throw new IllegalStateException("Station limit reached");
        }
        Station station = new Station(UUID.randomUUID(), owner, name, url, isPublic);
        stations.put(station.id(), station);
        setDirty();
        return station;
    }

    public Station update(UUID player, UUID id, String name, String url, boolean isPublic) {
        Station previous = ownedBy(player, id);
        Station station = new Station(id, previous.owner(), name, url, isPublic);
        stations.put(id, station);
        setDirty();
        return station;
    }

    public void delete(UUID player, UUID id) {
        ownedBy(player, id);
        stations.remove(id);
        setDirty();
    }

    public Optional<Station> find(UUID id) {
        return Optional.ofNullable(stations.get(id));
    }

    public Optional<Station> findSelectable(UUID player, UUID id) {
        return find(id).filter(station -> station.selectableBy(player));
    }

    public List<Station> visibleTo(UUID player) {
        return stations.values().stream().filter(station -> station.selectableBy(player)).sorted(BY_NAME).toList();
    }

    private Station ownedBy(UUID player, UUID id) {
        Station station = find(id).orElseThrow(() -> new IllegalArgumentException("Station not found"));
        if (!station.owner().equals(player)) throw new SecurityException("Only the station owner can change it");
        return station;
    }

    private static DataResult<StationCatalog> read(List<Station> saved) {
        if (saved.size() > MAX_STATIONS) return DataResult.error(() -> "Too many saved stations");
        var catalog = new StationCatalog();
        Map<UUID, Integer> owners = new HashMap<>();
        for (Station station : saved) {
            if (catalog.stations.putIfAbsent(station.id(), station) != null) return DataResult.error(() -> "Duplicate station ID");
            if (owners.merge(station.owner(), 1, Integer::sum) > MAX_PER_OWNER) return DataResult.error(() -> "Too many stations for one owner");
        }
        return DataResult.success(catalog);
    }
}
