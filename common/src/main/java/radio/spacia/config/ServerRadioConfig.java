package radio.spacia.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Server-wide audio budgets, read once when the server's media service starts. */
public record ServerRadioConfig(int maxActiveStations, int maxStationsPerPlayer, int maxEmittersPerPlayer,
                                int maxTotalEmitters, int audibleRange, int idleGraceSeconds) {
    public static final ServerRadioConfig DEFAULTS = new ServerRadioConfig(4, 4, 32, 64, 48, 10);
    private static final Logger LOGGER = LoggerFactory.getLogger("Spatial Radio");
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().setStrictness(Strictness.STRICT).create();

    public ServerRadioConfig {
        check("maxActiveStations", maxActiveStations, 1, 16);
        check("maxStationsPerPlayer", maxStationsPerPlayer, 1, 16);
        check("maxEmittersPerPlayer", maxEmittersPerPlayer, 1, 32);
        check("maxTotalEmitters", maxTotalEmitters, 1, 4096);
        check("audibleRange", audibleRange, 4, 128);
        check("idleGraceSeconds", idleGraceSeconds, 0, 120);
    }

    public static ServerRadioConfig load(Path file) {
        try {
            if (Files.notExists(file)) {
                Path parent = file.getParent();
                if (parent != null) Files.createDirectories(parent);
                Files.writeString(file, JSON.toJson(DEFAULTS) + "\n", StandardOpenOption.CREATE_NEW);
                return DEFAULTS;
            }
            JsonElement saved;
            try (var reader = Files.newBufferedReader(file)) { saved = JSON.fromJson(reader, JsonElement.class); }
            if (saved == null || !saved.isJsonObject()) throw new JsonParseException("Expected settings object");
            var object = saved.getAsJsonObject();
            return new ServerRadioConfig(integer(object, "maxActiveStations", 4, 1, 16),
                    integer(object, "maxStationsPerPlayer", 4, 1, 16), integer(object, "maxEmittersPerPlayer", 32, 1, 32),
                    integer(object, "maxTotalEmitters", 64, 1, 4096), integer(object, "audibleRange", 48, 4, 128),
                    integer(object, "idleGraceSeconds", 10, 0, 120));
        } catch (IOException | JsonParseException error) {
            LOGGER.warn("Cannot read server radio settings; using defaults ({})", error.getClass().getSimpleName());
            return DEFAULTS;
        }
    }

    private static int integer(JsonObject object, String key, int fallback, int minimum, int maximum) {
        var value = object.get(key);
        if (value == null) return fallback;
        try {
            if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) {
                int parsed = value.getAsBigDecimal().intValueExact();
                if (parsed >= minimum && parsed <= maximum) return parsed;
            }
        } catch (ArithmeticException | NumberFormatException invalidNumber) { }
        LOGGER.warn("Invalid server radio setting {}; using {}", key, fallback);
        return fallback;
    }

    private static void check(String key, int value, int minimum, int maximum) {
        if (value < minimum || value > maximum) throw new IllegalArgumentException("Invalid server radio setting " + key);
    }
}
