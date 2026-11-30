package radio.spacia.station;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.net.URI;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import radio.spacia.server.ingest.SecureHttpStream;

public record Station(UUID id, UUID owner, String name, String url, boolean isPublic) {
    private static final Codec<String> NAME = Codec.STRING.comapFlatMap(Station::readName, value -> value);
    private static final Codec<String> URL = Codec.STRING.comapFlatMap(Station::readUrl, value -> value);
    public static final Codec<Station> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(Station::id),
            UUIDUtil.CODEC.fieldOf("owner").forGetter(Station::owner),
            NAME.fieldOf("name").forGetter(Station::name),
            URL.fieldOf("url").forGetter(Station::url),
            Codec.BOOL.fieldOf("public").forGetter(Station::isPublic)
    ).apply(i, Station::new));

    public Station {
        Objects.requireNonNull(id);
        Objects.requireNonNull(owner);
        name = readName(Objects.requireNonNull(name)).getOrThrow(IllegalArgumentException::new);
        url = readUrl(Objects.requireNonNull(url)).getOrThrow(IllegalArgumentException::new);
    }

    public boolean selectableBy(UUID player) {
        return isPublic || owner.equals(player);
    }

    private static DataResult<String> readName(String input) {
        String name = input.strip();
        if (name.isEmpty() || name.length() > 48 || name.codePoints().anyMatch(c -> Character.isISOControl(c) || c == '\u00a7')) {
            return DataResult.error(() -> "Station names must contain 1 to 48 plain characters");
        }
        return DataResult.success(name);
    }

    private static DataResult<String> readUrl(String input) {
        String url = input.strip();
        try {
            SecureHttpStream.validateUri(URI.create(url));
            return DataResult.success(url);
        } catch (IllegalArgumentException error) {
            return DataResult.error(() -> "Enter a valid HTTP(S) stream URL");
        }
    }
}
