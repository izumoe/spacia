package radio.spacia.client.audio;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
        assertEquals(1, saved.size(), "Server settings must not enter the personal settings file");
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
}
