package radio.spacia.client.audio;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Personal volume persists locally; hearing range belongs to the connected server. */
public final class ClientRadioSettings {
    private static Path file;
    private static int volume = 100;
    private static int range = 48;

    public static void initialize(Path path) {
        file = path;
        volume = 100;
        try {
            if (!Files.isRegularFile(path) || Files.size(path) > 4096) return;
            var json = JsonParser.parseString(Files.readString(path));
            if (!json.isJsonObject()) return;
            var saved = json.getAsJsonObject().get("volume");
            if (saved == null || !saved.isJsonPrimitive() || !saved.getAsJsonPrimitive().isNumber()) return;
            int value = saved.getAsBigDecimal().intValueExact();
            if (value >= 0 && value <= 100) volume = value;
        } catch (IOException | com.google.gson.JsonParseException | ArithmeticException | NumberFormatException invalidFile) { }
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

    public static void save() throws IOException {
        if (file == null) throw new IllegalStateException("Radio settings have not been initialized");
        var target = file.toAbsolutePath();
        if (Files.exists(target) && !Files.isRegularFile(target)) throw new IOException("Radio settings path is not a regular file");
        Files.createDirectories(target.getParent());
        var temporary = Files.createTempFile(target.getParent(), "spatial-radio-client-", ".tmp");
        try {
            Files.writeString(temporary, "{\n  \"volume\": " + volume + "\n}\n");
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temporary); }
    }

    private ClientRadioSettings() {}
}
