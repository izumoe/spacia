package radio.spacia.config;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ServerRadioConfigTest {
    @Test
    void createsCompleteDefaultsOnlyWhenTheFileIsMissing(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("config/spatial_radio-server.json");
        assertEquals(ServerRadioConfig.DEFAULTS, ServerRadioConfig.load(file));
        var json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals(6, json.size());
        assertEquals(4, json.get("maxActiveStations").getAsInt());
        assertEquals(4, json.get("maxStationsPerPlayer").getAsInt());
        assertEquals(32, json.get("maxEmittersPerPlayer").getAsInt());
        assertEquals(64, json.get("maxTotalEmitters").getAsInt());
        assertEquals(48, json.get("audibleRange").getAsInt());
        assertEquals(10, json.get("idleGraceSeconds").getAsInt());
        String saved = Files.readString(file);
        assertEquals(ServerRadioConfig.DEFAULTS, ServerRadioConfig.load(file));
        assertEquals(saved, Files.readString(file));
    }

    @Test
    void readsPartialConfigurationWithoutRewritingIt(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("settings.json");
        String saved = "{\"maxActiveStations\":8,\"audibleRange\":80,\"unknown\":true}";
        Files.writeString(file, saved);
        assertEquals(new ServerRadioConfig(8, 4, 32, 64, 80, 10), ServerRadioConfig.load(file));
        assertEquals(saved, Files.readString(file));
    }

    @Test
    void acceptsEveryInclusiveBoundaryAndRejectsConstructedValuesOutsideIt(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("settings.json");
        Files.writeString(file, "{\"maxActiveStations\":1,\"maxStationsPerPlayer\":1,\"maxEmittersPerPlayer\":1,\"maxTotalEmitters\":1,\"audibleRange\":4,\"idleGraceSeconds\":0}");
        assertEquals(new ServerRadioConfig(1, 1, 1, 1, 4, 0), ServerRadioConfig.load(file));
        Files.writeString(file, "{\"maxActiveStations\":16,\"maxStationsPerPlayer\":16,\"maxEmittersPerPlayer\":32,\"maxTotalEmitters\":4096,\"audibleRange\":128,\"idleGraceSeconds\":120}");
        assertEquals(new ServerRadioConfig(16, 16, 32, 4096, 128, 120), ServerRadioConfig.load(file));
        for (int value : new int[]{0, 17}) assertThrows(IllegalArgumentException.class, () -> new ServerRadioConfig(value, 4, 32, 64, 48, 10));
        for (int value : new int[]{0, 17}) assertThrows(IllegalArgumentException.class, () -> new ServerRadioConfig(4, value, 32, 64, 48, 10));
        for (int value : new int[]{0, 33}) assertThrows(IllegalArgumentException.class, () -> new ServerRadioConfig(4, 4, value, 64, 48, 10));
        for (int value : new int[]{0, 4097}) assertThrows(IllegalArgumentException.class, () -> new ServerRadioConfig(4, 4, 32, value, 48, 10));
        for (int value : new int[]{3, 129}) assertThrows(IllegalArgumentException.class, () -> new ServerRadioConfig(4, 4, 32, 64, value, 10));
        for (int value : new int[]{-1, 121}) assertThrows(IllegalArgumentException.class, () -> new ServerRadioConfig(4, 4, 32, 64, 48, value));
    }

    @Test
    void invalidFieldsFallBackIndividuallyWithoutDiscardingValidSettings(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("settings.json");
        for (String invalid : List.of("0", "17", "1.5", "2147483648", "1e9999", "true", "null", "[]", "{}", "\"sensitive-value\"")) {
            String saved = "{\"maxActiveStations\":" + invalid + ",\"audibleRange\":72}";
            Files.writeString(file, saved);
            try (var warnings = new Warnings()) {
                assertEquals(new ServerRadioConfig(4, 4, 32, 64, 72, 10), ServerRadioConfig.load(file), invalid);
                assertEquals(1, warnings.messages.size());
                assertTrue(warnings.messages.getFirst().contains("maxActiveStations"));
                assertFalse(warnings.messages.getFirst().contains("sensitive-value"));
                assertEquals(saved, Files.readString(file));
            }
        }
    }

    @Test
    void malformedDocumentsFallBackWithoutOverwritingOrLoggingTheirContents(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("settings.json");
        for (String saved : List.of("", "null", "[]", "true", "{", "{\"audibleRange\":", "{} trailing-sensitive-value")) {
            Files.writeString(file, saved);
            try (var warnings = new Warnings()) {
                assertEquals(ServerRadioConfig.DEFAULTS, ServerRadioConfig.load(file), saved);
                assertEquals(1, warnings.messages.size());
                assertFalse(warnings.messages.getFirst().contains("sensitive-value"));
                assertEquals(saved, Files.readString(file));
            }
        }
    }

    @Test
    void everySettingUsesItsOwnDefaultAndBounds(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("settings.json");
        String[] keys = {"maxActiveStations", "maxStationsPerPlayer", "maxEmittersPerPlayer", "maxTotalEmitters", "audibleRange", "idleGraceSeconds"};
        int[] tooSmall = {0, 0, 0, 0, 3, -1}, tooLarge = {17, 17, 33, 4097, 129, 121};
        for (int i = 0; i < keys.length; i++) for (int invalid : new int[]{tooSmall[i], tooLarge[i]}) {
            String saved = "{\"" + keys[i] + "\":" + invalid + "}";
            Files.writeString(file, saved);
            try (var warnings = new Warnings()) {
                assertEquals(ServerRadioConfig.DEFAULTS, ServerRadioConfig.load(file));
                assertEquals(1, warnings.messages.size());
                assertTrue(warnings.messages.getFirst().contains(keys[i]));
                assertEquals(saved, Files.readString(file));
            }
        }
    }

    @Test
    void unreadablePathsUseDefaultsAndReportTheProblem(@TempDir Path directory) {
        try (var warnings = new Warnings()) {
            assertEquals(ServerRadioConfig.DEFAULTS, ServerRadioConfig.load(directory));
            assertEquals(1, warnings.messages.size());
        }
    }

    private static final class Warnings extends AbstractAppender implements AutoCloseable {
        final List<String> messages = new ArrayList<>();
        private final org.apache.logging.log4j.core.Logger logger = (org.apache.logging.log4j.core.Logger)LogManager.getLogger("Spatial Radio");
        private final boolean additive = logger.isAdditive();
        private final Level level = logger.getLevel();

        Warnings() {
            super("server-radio-config-test", null, null, false, null);
            start(); logger.setAdditive(false); logger.setLevel(Level.WARN); logger.addAppender(this);
        }
        @Override public void append(LogEvent event) { messages.add(event.getMessage().getFormattedMessage()); }
        @Override public void close() { logger.removeAppender(this); logger.setAdditive(additive); logger.setLevel(level); stop(); }
    }
}
