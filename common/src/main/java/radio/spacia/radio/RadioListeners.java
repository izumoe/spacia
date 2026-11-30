package radio.spacia.radio;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import radio.spacia.config.ServerRadioConfig;

/** Selects nearby emitters without opening streams or retaining game-world objects. */
final class RadioListeners {
    record Key(UUID player, UUID radio) {}
    record Listener(UUID player, Identifier dimension, double x, double y, double z) {}
    record Emitter(UUID radio, UUID station, Identifier dimension, double x, double y, double z, int volume) {}
    private record Candidate(Key key, Emitter emitter, double distance) {}

    static Map<Key, Emitter> select(List<Listener> listeners, List<Emitter> emitters, Set<Key> previous) {
        return select(listeners, emitters, previous, ServerRadioConfig.DEFAULTS);
    }

    static Map<Key, Emitter> select(List<Listener> listeners, List<Emitter> emitters, Set<Key> previous, ServerRadioConfig settings) {
        var candidates = new ArrayList<Candidate>();
        for (var listener : listeners) for (var emitter : emitters) {
            if (emitter.volume() == 0 || !listener.dimension().equals(emitter.dimension())) continue;
            var key = new Key(listener.player(), emitter.radio());
            double dx = listener.x() - emitter.x(), dy = listener.y() - emitter.y(), dz = listener.z() - emitter.z();
            double distance = dx * dx + dy * dy + dz * dz;
            int radius = settings.audibleRange() + (previous.contains(key) ? 6 : 2);
            if (distance <= radius * radius) candidates.add(new Candidate(key, emitter, distance));
        }
        candidates.sort(Comparator.comparingDouble(Candidate::distance)
                .thenComparing(candidate -> candidate.key().radio()).thenComparing(candidate -> candidate.key().player()));
        var selected = new LinkedHashMap<Key, Emitter>();
        var stationIds = new HashSet<UUID>();
        var playerStations = new HashMap<UUID, Set<UUID>>();
        var counts = new HashMap<UUID, Integer>();
        for (var candidate : candidates) {
            if (selected.size() >= settings.maxTotalEmitters()) break;
            int count = counts.getOrDefault(candidate.key().player(), 0);
            if (count >= settings.maxEmittersPerPlayer()
                    || !stationIds.contains(candidate.emitter().station()) && stationIds.size() >= settings.maxActiveStations()) continue;
            var stations = playerStations.get(candidate.key().player());
            if (stations != null && !stations.contains(candidate.emitter().station()) && stations.size() >= settings.maxStationsPerPlayer()) continue;
            if (stations == null) {
                stations = new HashSet<>(); playerStations.put(candidate.key().player(), stations);
            }
            stations.add(candidate.emitter().station());
            stationIds.add(candidate.emitter().station());
            counts.put(candidate.key().player(), count + 1);
            selected.put(candidate.key(), candidate.emitter());
        }
        return Map.copyOf(selected);
    }

    private RadioListeners() {}
}
