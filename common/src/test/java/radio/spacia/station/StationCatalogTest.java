package radio.spacia.station;

import com.mojang.serialization.JsonOps;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class StationCatalogTest {
    private static final UUID OWNER = UUID.randomUUID(), OTHER = UUID.randomUUID();
    private static final String URL = "https://example.com/radio.mp3";

    @Test
    void privateStationsAreOnlySelectableByTheirOwner() {
        var catalog = new StationCatalog();
        var station = catalog.create(OWNER, "Late night", URL, false);
        assertEquals(station, catalog.findSelectable(OWNER, station.id()).orElseThrow());
        assertTrue(catalog.findSelectable(OTHER, station.id()).isEmpty());
        assertTrue(catalog.visibleTo(OTHER).isEmpty());
        assertEquals(1, catalog.visibleTo(OWNER).size());
    }

    @Test
    void publicStationsCanBeSelectedButOnlyTheirOwnerCanChangeThem() {
        var catalog = new StationCatalog();
        var station = catalog.create(OWNER, "Shared", URL, true);
        assertEquals(station, catalog.findSelectable(OTHER, station.id()).orElseThrow());
        assertThrows(SecurityException.class, () -> catalog.update(OTHER, station.id(), "Taken", URL, false));
        assertThrows(SecurityException.class, () -> catalog.delete(OTHER, station.id()));
        assertEquals("Shared", catalog.findSelectable(OWNER, station.id()).orElseThrow().name());
        catalog.update(OWNER, station.id(), "Mine", URL, false);
        assertTrue(catalog.findSelectable(OTHER, station.id()).isEmpty());
        catalog.delete(OWNER, station.id());
        assertTrue(catalog.visibleTo(OWNER).isEmpty());
    }

    @Test
    void savesOwnershipVisibilityAndUrlsWithoutLosingStations() {
        var catalog = new StationCatalog();
        var mine = catalog.create(OWNER, " Private ", URL, false);
        var shared = catalog.create(OTHER, "Public", URL + "?quality=high", true);
        var json = StationCatalog.CODEC.encodeStart(JsonOps.INSTANCE, catalog).getOrThrow();
        var loaded = StationCatalog.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        assertEquals("Private", loaded.findSelectable(OWNER, mine.id()).orElseThrow().name());
        assertEquals(shared, loaded.findSelectable(OWNER, shared.id()).orElseThrow());
        assertTrue(loaded.findSelectable(OTHER, mine.id()).isEmpty());
        assertFalse(loaded.isDirty());
        loaded.update(OWNER, mine.id(), "Changed", URL, true);
        assertTrue(loaded.isDirty());
    }

    @Test
    void writesAndReadsTheActualCompressedNbtSaveFormat(@TempDir Path directory) throws Exception {
        var catalog = new StationCatalog();
        var station = catalog.create(OWNER, "Saved station", URL, false);
        var tag = new CompoundTag();
        tag.put("data", StationCatalog.CODEC.encodeStart(NbtOps.INSTANCE, catalog).getOrThrow());
        Path path = directory.resolve("stations.dat");
        NbtIo.writeCompressed(tag, path);
        var saved = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
        var loaded = StationCatalog.CODEC.parse(NbtOps.INSTANCE, saved.get("data")).getOrThrow();
        assertEquals(station, loaded.findSelectable(OWNER, station.id()).orElseThrow());
        assertTrue(loaded.findSelectable(OTHER, station.id()).isEmpty());
    }

    @Test
    void rejectsInvalidNamesUrlsAndMissingStationsWithoutChangingTheCatalog() {
        var catalog = new StationCatalog();
        for (String name : new String[]{"", "  ", "x".repeat(49), "line\nbreak", "bad\u00a7name"}) {
            assertThrows(IllegalArgumentException.class, () -> catalog.create(OWNER, name, URL, false));
        }
        for (String url : new String[]{"", "file:///tmp/radio", "https://user:password@example.com/radio", "https://example.com/#fragment"}) {
            assertThrows(IllegalArgumentException.class, () -> catalog.create(OWNER, "Station", url, true));
        }
        assertThrows(IllegalArgumentException.class, () -> catalog.update(OWNER, UUID.randomUUID(), "Missing", URL, true));
        assertThrows(IllegalArgumentException.class, () -> catalog.delete(OWNER, UUID.randomUUID()));
        assertTrue(catalog.visibleTo(OWNER).isEmpty());
    }

    @Test
    void boundsEachPlayersSavedStationsAndAllowsEditsAtTheLimit() {
        var catalog = new StationCatalog();
        Station first = null;
        for (int i = 0; i < 32; i++) {
            var station = catalog.create(OWNER, "Station " + i, URL, false);
            if (first == null) first = station;
        }
        assertThrows(IllegalStateException.class, () -> catalog.create(OWNER, "Too many", URL, false));
        catalog.update(OWNER, first.id(), "Renamed", URL, true);
        assertEquals(32, catalog.visibleTo(OWNER).size());
        assertDoesNotThrow(() -> catalog.create(OTHER, "Other", URL, false));
    }

    @Test
    void boundsTheWorldDirectoryAndReclaimsDeletedSlots() {
        var catalog = new StationCatalog();
        Station first = null;
        for (int owner = 0; owner < 8; owner++) {
            UUID player = UUID.randomUUID();
            for (int i = 0; i < 32; i++) {
                var station = catalog.create(player, "Station " + i, URL, true);
                if (first == null) first = station;
            }
        }
        assertThrows(IllegalStateException.class, () -> catalog.create(OWNER, "Full", URL, true));
        catalog.delete(first.owner(), first.id());
        assertDoesNotThrow(() -> catalog.create(OWNER, "Available", URL, true));
    }

    @Test
    void rejectsMalformedSavedStationsAndDuplicateIds() {
        var catalog = new StationCatalog();
        catalog.create(OWNER, "Station", URL, false);
        var json = StationCatalog.CODEC.encodeStart(JsonOps.INSTANCE, catalog).getOrThrow().getAsJsonArray();
        json.add(json.get(0).deepCopy());
        assertTrue(StationCatalog.CODEC.parse(JsonOps.INSTANCE, json).isError());
        json.remove(1);
        json.get(0).getAsJsonObject().addProperty("name", "");
        assertTrue(StationCatalog.CODEC.parse(JsonOps.INSTANCE, json).isError());
    }

    @Test
    void rejectsSavedDataBeyondOwnerAndWorldLimits() {
        var saved = new java.util.ArrayList<Station>();
        for (int i = 0; i < 33; i++) saved.add(new Station(UUID.randomUUID(), OWNER, "Station", URL, false));
        var ownerJson = Station.CODEC.listOf().encodeStart(JsonOps.INSTANCE, saved).getOrThrow();
        assertTrue(StationCatalog.CODEC.parse(JsonOps.INSTANCE, ownerJson).isError());
        saved.clear();
        for (int i = 0; i < 257; i++) saved.add(new Station(UUID.randomUUID(), UUID.randomUUID(), "Station", URL, true));
        var worldJson = Station.CODEC.listOf().encodeStart(JsonOps.INSTANCE, saved).getOrThrow();
        assertTrue(StationCatalog.CODEC.parse(JsonOps.INSTANCE, worldJson).isError());
    }

    @Test
    void presentsStationsInStableNameOrderWithoutExposingMutableStorage() {
        var catalog = new StationCatalog();
        var later = catalog.create(OWNER, "Zulu", URL, false);
        var earlier = catalog.create(OTHER, "alpha", URL, true);
        var visible = catalog.visibleTo(OWNER);
        assertEquals(java.util.List.of(earlier, later), visible);
        assertThrows(UnsupportedOperationException.class, visible::clear);
        catalog.delete(OWNER, later.id());
        assertEquals(2, visible.size());
        assertEquals(1, catalog.visibleTo(OWNER).size());
    }
}
