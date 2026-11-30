package radio.spacia.client.audio;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClientRadioSettingsTest {
    @TempDir Path directory;

    @AfterEach void reset() {
        ClientRadioSettings.initialize(directory.resolve("absent.json"));
        ClientRadioSettings.resetRange();
    }

    @Test void missingFileUsesFullVolumeWithoutWritingDuringLoad() {
        var file = directory.resolve("config/client.json");
        ClientRadioSettings.initialize(file);
        assertEquals(100, ClientRadioSettings.volume());
        assertFalse(Files.exists(file));
    }

    @Test void savesVolumeAndLoadsItIndependentlyOfTheServerRange() throws IOException {
        var file = directory.resolve("config/client.json");
        ClientRadioSettings.initialize(file);
        ClientRadioSettings.setVolume(37);
        ClientRadioSettings.setRange(96);
        ClientRadioSettings.save();
        var saved = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals(37, saved.get("volume").getAsInt());
        assertEquals(2, saved.size(), "Only personal settings must enter the settings file");
        assertFalse(saved.has("range"));
        assertEquals(0, saved.getAsJsonArray("favourites").size());
        ClientRadioSettings.setVolume(0);
        ClientRadioSettings.initialize(file);
        assertEquals(37, ClientRadioSettings.volume());
        assertEquals(96, ClientRadioSettings.range());
        ClientRadioSettings.resetRange();
        assertEquals(48, ClientRadioSettings.range());
        assertEquals(37, ClientRadioSettings.volume());
    }

    @Test void malformedOrInvalidSavedValuesUseFullVolume() throws IOException {
        var file = directory.resolve("client.json");
        for (var json : new String[]{"broken", "[]", "null", "{}", "{\"volume\":null}", "{\"volume\":true}",
                "{\"volume\":\"25\"}", "{\"volume\":-1}", "{\"volume\":101}", "{\"volume\":25.5}",
                "{\"volume\":4294967296}", "{\"volume\":1e100}", "{\"volume\":1e999999999999}",
                "{\"volume\":1e-999999999999}", " ".repeat(4097)}) {
            Files.writeString(file, json);
            ClientRadioSettings.setVolume(12);
            ClientRadioSettings.initialize(file);
            assertEquals(100, ClientRadioSettings.volume(), json);
            assertEquals(json, Files.readString(file), "Loading must not overwrite an invalid file");
        }
    }

    @Test void acceptsVolumeBoundariesAndIgnoresUnknownKeys() throws IOException {
        var file = directory.resolve("client.json");
        for (int volume : new int[]{0, 1, 99, 100}) {
            Files.writeString(file, "{\"volume\":" + volume + ",\"other\":true}");
            ClientRadioSettings.initialize(file);
            assertEquals(volume, ClientRadioSettings.volume());
            ClientRadioSettings.setVolume(volume);
        }
    }

    @Test void rejectsInvalidRuntimeValuesWithoutChangingExistingSettings() {
        ClientRadioSettings.setVolume(42);
        ClientRadioSettings.setRange(64);
        for (int volume : new int[]{-1, 101, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> ClientRadioSettings.setVolume(volume));
            assertEquals(42, ClientRadioSettings.volume());
        }
        for (int range : new int[]{-1, 0, 3, 129, Integer.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> ClientRadioSettings.setRange(range));
            assertEquals(64, ClientRadioSettings.range());
        }
        ClientRadioSettings.setRange(4);
        assertEquals(4, ClientRadioSettings.range());
        ClientRadioSettings.setRange(128);
        assertEquals(128, ClientRadioSettings.range());
    }

    @Test void anUnreadableFileFallsBackAndFailedSavesReportIoFailure() {
        ClientRadioSettings.initialize(directory);
        assertEquals(100, ClientRadioSettings.volume());
        assertThrows(IOException.class, ClientRadioSettings::save);
        assertTrue(Files.isDirectory(directory), "Failed saves must not replace directories");
    }

    @Test void favouritesPersistOnceAndCanBeRemovedWithoutChangingVolumeOrRange() throws IOException {
        var file = directory.resolve("client.json");
        var first = UUID.fromString("00000000-0000-0000-0000-000000000001");
        var second = UUID.fromString("00000000-0000-0000-0000-000000000002");
        ClientRadioSettings.initialize(file);
        ClientRadioSettings.setVolume(37);
        ClientRadioSettings.setRange(96);
        ClientRadioSettings.setFavourite(first, true);
        ClientRadioSettings.setFavourite(first, true);
        ClientRadioSettings.setFavourite(second, true);
        ClientRadioSettings.setFavourite(second, false);
        ClientRadioSettings.save();
        var saved = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals(1, saved.getAsJsonArray("favourites").size());
        assertEquals(first.toString(), saved.getAsJsonArray("favourites").get(0).getAsString());
        ClientRadioSettings.setFavourite(first, false);
        ClientRadioSettings.initialize(file);
        assertTrue(ClientRadioSettings.isFavourite(first));
        assertFalse(ClientRadioSettings.isFavourite(second));
        assertEquals(37, ClientRadioSettings.volume());
        assertEquals(96, ClientRadioSettings.range());
        ClientRadioSettings.setFavourite(first, false);
        ClientRadioSettings.save();
        ClientRadioSettings.initialize(file);
        assertFalse(ClientRadioSettings.isFavourite(first));
    }

    @Test void loadingResetsFavouritesAndReadsThemIndependentlyOfInvalidVolume() throws IOException {
        var file = directory.resolve("client.json");
        var station = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");
        ClientRadioSettings.initialize(file);
        ClientRadioSettings.setFavourite(station, true);
        ClientRadioSettings.initialize(file);
        assertFalse(ClientRadioSettings.isFavourite(station));
        Files.writeString(file, "{\"volume\":\"invalid\",\"favourites\":[\"" + station + "\"]}");
        ClientRadioSettings.initialize(file);
        assertEquals(100, ClientRadioSettings.volume());
        assertTrue(ClientRadioSettings.isFavourite(station));
        Files.writeString(file, "{\"volume\":1e999999999999,\"favourites\":[\"" + station + "\"]}");
        ClientRadioSettings.initialize(file);
        assertEquals(100, ClientRadioSettings.volume());
        assertTrue(ClientRadioSettings.isFavourite(station));
    }

    @Test void invalidFavouritesNeverDiscardValidPersonalSettings() throws IOException {
        var file = directory.resolve("client.json");
        var station = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");
        for (var favourites : new String[]{"null", "true", "12", "{}", "\"invalid\"", "[]",
                "[null,true,12,{},[],\"bad\",\"1-1-1-1-1\"]"}) {
            Files.writeString(file, "{\"volume\":23,\"favourites\":" + favourites + "}");
            ClientRadioSettings.initialize(file);
            assertEquals(23, ClientRadioSettings.volume(), favourites);
            assertFalse(ClientRadioSettings.isFavourite(station), favourites);
        }
        Files.writeString(file, "{\"volume\":23,\"favourites\":[null,\"bad\",\"" + station.toString().toUpperCase()
                + "\",\"" + station + "\",false]}");
        ClientRadioSettings.initialize(file);
        assertTrue(ClientRadioSettings.isFavourite(station));
        ClientRadioSettings.save();
        assertEquals(1, JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonArray("favourites").size());
    }

    @Test void largerFavouriteCollectionsRoundTripAndOversizedFilesLeaveDefaults() throws IOException {
        var file = directory.resolve("client.json");
        ClientRadioSettings.initialize(file);
        ClientRadioSettings.setVolume(41);
        for (int i = 0; i < 1000; i++) ClientRadioSettings.setFavourite(new UUID(0, i), true);
        ClientRadioSettings.save();
        assertTrue(Files.size(file) > 4096);
        ClientRadioSettings.initialize(file);
        assertEquals(41, ClientRadioSettings.volume());
        for (int i = 0; i < 1000; i++) assertTrue(ClientRadioSettings.isFavourite(new UUID(0, i)), "Station " + i);
        Files.writeString(file, "{\"volume\":1,\"favourites\":[\"" + new UUID(0, 0) + "\"],\"padding\":\""
                + " ".repeat(1024 * 1024) + "\"}");
        ClientRadioSettings.initialize(file);
        assertEquals(100, ClientRadioSettings.volume());
        assertFalse(ClientRadioSettings.isFavourite(new UUID(0, 0)));
    }

    @Test void oversizeSavesFailWithoutReplacingPreviouslySavedSettings() throws IOException {
        var file = directory.resolve("client.json");
        ClientRadioSettings.initialize(file);
        ClientRadioSettings.setVolume(31);
        ClientRadioSettings.save();
        var original = Files.readString(file);
        for (int i = 0; i < 30000; i++) ClientRadioSettings.setFavourite(new UUID(0, i), true);
        assertThrows(IOException.class, ClientRadioSettings::save);
        assertEquals(original, Files.readString(file));
    }
}
