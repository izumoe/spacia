package radio.spacia.station;

import com.mojang.serialization.JsonOps;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class SpeakerGroupsTest {
    private static final UUID OWNER = UUID.randomUUID(), OTHER = UUID.randomUUID(), STATION = UUID.randomUUID();

    @Test
    void sharesStationAndPowerAsOneConfiguration() {
        var groups = new SpeakerGroups();
        var group = groups.create(OWNER, "Downstairs", STATION, true);
        assertEquals(STATION, group.station());
        assertTrue(group.enabled());
        UUID nextStation = UUID.randomUUID();
        groups.configure(OWNER, group.id(), nextStation, false);
        var configured = groups.find(OWNER, group.id()).orElseThrow();
        assertEquals(nextStation, configured.station());
        assertFalse(configured.enabled());
        assertEquals(group.id(), configured.id());
        assertEquals(OWNER, configured.owner());
        assertEquals("Downstairs", configured.name());
        assertTrue(groups.isDirty());
    }

    @Test
    void onlyTheOwnerCanSeeOrChangeTheirGroups() {
        var groups = new SpeakerGroups();
        var group = groups.create(OWNER, "Kitchen", STATION, true);
        assertTrue(groups.find(OTHER, group.id()).isEmpty());
        assertTrue(groups.ownedBy(OTHER).isEmpty());
        assertEquals(group, groups.find(group.id()).orElseThrow());
        groups.setDirty(false);
        assertThrows(SecurityException.class, () -> groups.rename(OTHER, group.id(), "Taken"));
        assertThrows(SecurityException.class, () -> groups.configure(OTHER, group.id(), null, false));
        assertThrows(SecurityException.class, () -> groups.delete(OTHER, group.id()));
        assertEquals(group, groups.find(OWNER, group.id()).orElseThrow());
        assertFalse(groups.isDirty());
    }

    @Test
    void unconfiguredGroupsCannotBeEnabled() {
        var groups = new SpeakerGroups();
        var group = groups.create(OWNER, "No station", null, true);
        assertNull(group.station());
        assertFalse(group.enabled());
        groups.configure(OWNER, group.id(), STATION, true);
        assertTrue(groups.find(OWNER, group.id()).orElseThrow().enabled());
        groups.configure(OWNER, group.id(), null, true);
        var cleared = groups.find(OWNER, group.id()).orElseThrow();
        assertNull(cleared.station());
        assertFalse(cleared.enabled());
    }

    @Test
    void groupNamesAreUniquePerOwnerIgnoringCaseAndOuterWhitespace() {
        var groups = new SpeakerGroups();
        var first = groups.create(OWNER, "  Living room  ", STATION, true);
        var second = groups.create(OWNER, "Upstairs", null, false);
        assertEquals("Living room", first.name());
        groups.setDirty(false);
        assertThrows(IllegalArgumentException.class, () -> groups.create(OWNER, "LIVING ROOM", null, false));
        assertThrows(IllegalArgumentException.class, () -> groups.rename(OWNER, second.id(), " living ROOM "));
        assertEquals("Upstairs", groups.find(OWNER, second.id()).orElseThrow().name());
        assertFalse(groups.isDirty());
        assertDoesNotThrow(() -> groups.rename(OWNER, first.id(), "living ROOM"));
        assertDoesNotThrow(() -> groups.create(OTHER, "Living room", null, false));
    }

    @Test
    void rejectsInvalidNamesWithoutMutatingSavedGroups() {
        var groups = new SpeakerGroups();
        var group = groups.create(OWNER, "Valid", STATION, true);
        groups.setDirty(false);
        for (String name : new String[]{"", "  ", "x".repeat(49), "line\nbreak", "bad\u00a7name", "hidden\u200bname", "reversed\u202ename"}) {
            assertThrows(IllegalArgumentException.class, () -> groups.create(OWNER, name, STATION, true));
            assertThrows(IllegalArgumentException.class, () -> groups.rename(OWNER, group.id(), name));
        }
        assertEquals(List.of(group), groups.ownedBy(OWNER));
        assertFalse(groups.isDirty());
        assertDoesNotThrow(() -> groups.rename(OWNER, group.id(), "x".repeat(48)));
    }

    @Test
    void deletingAGroupRemovesItAndRejectsLaterMutations() {
        var groups = new SpeakerGroups();
        var group = groups.create(OWNER, "Office", STATION, false);
        groups.delete(OWNER, group.id());
        assertTrue(groups.find(group.id()).isEmpty());
        assertTrue(groups.find(OWNER, group.id()).isEmpty());
        assertTrue(groups.ownedBy(OWNER).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> groups.rename(OWNER, group.id(), "Missing"));
        assertThrows(IllegalArgumentException.class, () -> groups.configure(OWNER, group.id(), STATION, true));
        assertThrows(IllegalArgumentException.class, () -> groups.delete(OWNER, group.id()));
    }

    @Test
    void returnsAnImmutableSnapshotSortedByName() {
        var groups = new SpeakerGroups();
        var later = groups.create(OWNER, "Zulu", STATION, true);
        var earlier = groups.create(OWNER, "alpha", null, false);
        groups.create(OTHER, "Another owner", STATION, false);
        var owned = groups.ownedBy(OWNER);
        assertEquals(List.of(earlier, later), owned);
        assertThrows(UnsupportedOperationException.class, owned::clear);
        groups.rename(OWNER, later.id(), "Changed");
        assertEquals("Zulu", owned.getLast().name());
    }

    @Test
    void preservesConfiguredAndEmptyGroupsThroughJsonAndCompressedNbt(@TempDir Path directory) throws Exception {
        var groups = new SpeakerGroups();
        var configured = groups.create(OWNER, "House", STATION, true);
        var empty = groups.create(OTHER, "Outside", null, false);
        var json = SpeakerGroups.CODEC.encodeStart(JsonOps.INSTANCE, groups).getOrThrow();
        var fromJson = SpeakerGroups.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertEquals(configured, fromJson.find(OWNER, configured.id()).orElseThrow());
        assertEquals(empty, fromJson.find(OTHER, empty.id()).orElseThrow());
        assertFalse(fromJson.isDirty());
        var tag = new CompoundTag();
        tag.put("data", SpeakerGroups.CODEC.encodeStart(NbtOps.INSTANCE, groups).getOrThrow());
        Path path = directory.resolve("speaker_groups.dat");
        NbtIo.writeCompressed(tag, path);
        var saved = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
        var fromDisk = SpeakerGroups.CODEC.parse(NbtOps.INSTANCE, saved.get("data")).getOrThrow();
        assertEquals(configured, fromDisk.find(OWNER, configured.id()).orElseThrow());
        assertEquals(empty, fromDisk.find(OTHER, empty.id()).orElseThrow());
        assertTrue(fromDisk.find(OTHER, configured.id()).isEmpty());
    }

    @Test
    void boundsEachOwnersGroupsAndReclaimsDeletedSlots() {
        var groups = new SpeakerGroups();
        var first = groups.create(OWNER, "First", STATION, true);
        for (int i = 1; i < 32; i++) groups.create(OWNER, "Group " + i, null, false);
        assertThrows(IllegalStateException.class, () -> groups.create(OWNER, "Full", null, false));
        assertDoesNotThrow(() -> groups.configure(OWNER, first.id(), null, false));
        assertDoesNotThrow(() -> groups.rename(OWNER, first.id(), "Renamed"));
        groups.delete(OWNER, first.id());
        assertDoesNotThrow(() -> groups.create(OWNER, "Available", STATION, true));
        assertDoesNotThrow(() -> groups.create(OTHER, "Other", null, false));
    }

    @Test
    void boundsTheWorldDirectory() {
        var groups = new SpeakerGroups();
        SpeakerGroup first = null;
        for (int owner = 0; owner < 8; owner++) {
            UUID player = UUID.randomUUID();
            for (int i = 0; i < 32; i++) {
                var group = groups.create(player, "Group " + i, null, false);
                if (first == null) first = group;
            }
        }
        assertThrows(IllegalStateException.class, () -> groups.create(OWNER, "Full", null, false));
        groups.delete(first.owner(), first.id());
        assertDoesNotThrow(() -> groups.create(OWNER, "Available", STATION, true));
    }

    @Test
    void rejectsInvalidSavedNamesDuplicateIdsAndDuplicateOwnerNames() {
        var group = new SpeakerGroup(UUID.randomUUID(), OWNER, "Kitchen", STATION, true);
        var duplicateName = new SpeakerGroup(UUID.randomUUID(), OWNER, "KITCHEN", null, false);
        var duplicateId = new SpeakerGroup(group.id(), OTHER, "Different", null, false);
        assertTrue(SpeakerGroups.CODEC.parse(JsonOps.INSTANCE, save(List.of(group, duplicateName))).isError());
        assertTrue(SpeakerGroups.CODEC.parse(JsonOps.INSTANCE, save(List.of(group, duplicateId))).isError());
        var invalidName = save(List.of(group)).getAsJsonArray();
        invalidName.get(0).getAsJsonObject().addProperty("name", "");
        assertTrue(SpeakerGroups.CODEC.parse(JsonOps.INSTANCE, invalidName).isError());
    }

    @Test
    void rejectsSavedDataBeyondOwnerAndWorldLimits() {
        var saved = new ArrayList<SpeakerGroup>();
        for (int i = 0; i < 33; i++) saved.add(new SpeakerGroup(UUID.randomUUID(), OWNER, "Group " + i, STATION, false));
        assertTrue(SpeakerGroups.CODEC.parse(JsonOps.INSTANCE, save(saved)).isError());
        saved.clear();
        for (int i = 0; i < 257; i++) saved.add(new SpeakerGroup(UUID.randomUUID(), UUID.randomUUID(), "Group", null, false));
        assertTrue(SpeakerGroups.CODEC.parse(JsonOps.INSTANCE, save(saved)).isError());
    }

    private static com.google.gson.JsonElement save(List<SpeakerGroup> groups) {
        return SpeakerGroup.CODEC.listOf().encodeStart(JsonOps.INSTANCE, groups).getOrThrow();
    }
}
