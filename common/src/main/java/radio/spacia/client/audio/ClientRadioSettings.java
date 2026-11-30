package radio.spacia.client.audio;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** Personal volume and favourites persist locally; hearing range belongs to the connected server. */
public final class ClientRadioSettings {
    private static final int MAX_FILE_BYTES = 1024 * 1024;
    private static Path file;
    private static int volume = 100;
    private static int range = 48;
    private static final Set<UUID> favourites = new LinkedHashSet<>();

    public static void initialize(Path path) {
        file = path;
        volume = 100;
        favourites.clear();
        try {
            if (!Files.isRegularFile(path) || Files.size(path) > MAX_FILE_BYTES) return;
            var json = JsonParser.parseString(Files.readString(path));
            if (!json.isJsonObject()) return;
            var saved = json.getAsJsonObject().get("volume");
            if (saved != null && saved.isJsonPrimitive() && saved.getAsJsonPrimitive().isNumber()) {
                try {
                    int value = saved.getAsBigDecimal().intValueExact();
                    if (value >= 0 && value <= 100) volume = value;
                } catch (ArithmeticException | NumberFormatException invalidVolume) { }
            }
            var entries = json.getAsJsonObject().get("favourites");
            if (entries == null || !entries.isJsonArray()) return;
            for (var entry : entries.getAsJsonArray()) {
                if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isString()) continue;
                try {
                    var id = UUID.fromString(entry.getAsString());
                    if (id.toString().equalsIgnoreCase(entry.getAsString())) favourites.add(id);
                } catch (IllegalArgumentException invalidFavourite) { }
            }
        } catch (IOException | com.google.gson.JsonParseException invalidFile) { }
    }

    public static int volume() { return volume; }

    public static void setVolume(int percent) {
        if (percent < 0 || percent > 100) throw new IllegalArgumentException("Invalid personal radio volume");
        volume = percent;
    }

    public static int range() { return range; }

    public static void setRange(int blocks) {
        if (blocks < 4 || blocks > 128) throw new IllegalArgumentException("Invalid radio hearing range");
        range = blocks;
    }

    public static void resetRange() { range = 48; }

    public static boolean isFavourite(UUID station) { return favourites.contains(station); }

    public static void setFavourite(UUID station, boolean favourite) {
        java.util.Objects.requireNonNull(station);
        if (favourite) favourites.add(station);
        else favourites.remove(station);
    }

    public static void save() throws IOException {
        if (file == null) throw new IllegalStateException("Radio settings have not been initialized");
        var target = file.toAbsolutePath();
        if (Files.exists(target) && !Files.isRegularFile(target)) throw new IOException("Radio settings path is not a regular file");
        var json = new JsonObject();
        json.addProperty("volume", volume);
        var entries = new JsonArray();
        for (var station : favourites) entries.add(station.toString());
        json.add("favourites", entries);
        var contents = json + "\n";
        if (contents.length() > MAX_FILE_BYTES) throw new IOException("Personal radio settings are too large");
        Files.createDirectories(target.getParent());
        var temporary = Files.createTempFile(target.getParent(), "spatial-radio-client-", ".tmp");
        try {
            Files.writeString(temporary, contents);
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temporary); }
    }

    private ClientRadioSettings() {}
}
