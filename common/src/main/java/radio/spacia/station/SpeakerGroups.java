package radio.spacia.station;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

/** Owner-scoped station and power settings shared by linked speakers. */
public final class SpeakerGroups extends SavedData {
    private static final int MAX_GROUPS = 256;
    private static final int MAX_PER_OWNER = 32;
    private static final Comparator<SpeakerGroup> BY_NAME = Comparator.comparing(SpeakerGroup::name, String.CASE_INSENSITIVE_ORDER).thenComparing(SpeakerGroup::id);
    public static final Codec<SpeakerGroups> CODEC = SpeakerGroup.CODEC.listOf().flatXmap(SpeakerGroups::read,
            groups -> DataResult.success(groups.groups.values().stream().sorted(BY_NAME).toList()));
    public static final SavedDataType<SpeakerGroups> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("spatial_radio", "speaker_groups"), SpeakerGroups::new, CODEC, null);
    private final Map<UUID, SpeakerGroup> groups = new HashMap<>();

    public static SpeakerGroups get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    public SpeakerGroup create(UUID owner, String name, @Nullable UUID station, boolean enabled) {
        Objects.requireNonNull(owner);
        if (groups.size() >= MAX_GROUPS || groups.values().stream().filter(group -> group.owner().equals(owner)).count() >= MAX_PER_OWNER) {
            throw new IllegalStateException("Group limit reached");
        }
        var group = new SpeakerGroup(UUID.randomUUID(), owner, name, station, enabled);
        requireUniqueName(group);
        groups.put(group.id(), group);
        setDirty();
        return group;
    }

    public SpeakerGroup rename(UUID owner, UUID id, String name) {
        SpeakerGroup previous = requireOwned(owner, id);
        var group = new SpeakerGroup(id, previous.owner(), name, previous.station(), previous.enabled());
        requireUniqueName(group);
        groups.put(id, group);
        setDirty();
        return group;
    }

    public SpeakerGroup configure(UUID owner, UUID id, @Nullable UUID station, boolean enabled) {
        SpeakerGroup previous = requireOwned(owner, id);
        var group = new SpeakerGroup(id, previous.owner(), previous.name(), station, enabled);
        groups.put(id, group);
        setDirty();
        return group;
    }

    public void delete(UUID owner, UUID id) {
        requireOwned(owner, id);
        groups.remove(id);
        setDirty();
    }

    public Optional<SpeakerGroup> find(UUID id) {
        return Optional.ofNullable(groups.get(id));
    }

    public Optional<SpeakerGroup> find(UUID owner, UUID id) {
        return find(id).filter(group -> group.owner().equals(owner));
    }

    public List<SpeakerGroup> ownedBy(UUID owner) {
        return groups.values().stream().filter(group -> group.owner().equals(owner)).sorted(BY_NAME).toList();
    }

    private SpeakerGroup requireOwned(UUID owner, UUID id) {
        SpeakerGroup group = find(id).orElseThrow(() -> new IllegalArgumentException("Group not found"));
        if (!group.owner().equals(owner)) throw new SecurityException("Only the group owner can change it");
        return group;
    }

    private void requireUniqueName(SpeakerGroup candidate) {
        for (SpeakerGroup group : groups.values()) {
            if (group.owner().equals(candidate.owner()) && !group.id().equals(candidate.id()) && group.name().equalsIgnoreCase(candidate.name())) {
                throw new IllegalArgumentException("Group name already in use");
            }
        }
    }

    private static DataResult<SpeakerGroups> read(List<SpeakerGroup> saved) {
        if (saved.size() > MAX_GROUPS) return DataResult.error(() -> "Too many saved groups");
        var groups = new SpeakerGroups();
        Map<UUID, Set<String>> namesByOwner = new HashMap<>();
        for (SpeakerGroup group : saved) {
            if (groups.groups.putIfAbsent(group.id(), group) != null) return DataResult.error(() -> "Duplicate group ID");
            var names = namesByOwner.computeIfAbsent(group.owner(), ignored -> new TreeSet<>(String.CASE_INSENSITIVE_ORDER));
            if (!names.add(group.name())) return DataResult.error(() -> "Duplicate group name");
            if (names.size() > MAX_PER_OWNER) return DataResult.error(() -> "Too many groups for one owner");
        }
        return DataResult.success(groups);
    }
}
