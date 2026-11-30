package radio.spacia.station;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import org.jspecify.annotations.Nullable;

public record SpeakerGroup(UUID id, UUID owner, String name, @Nullable UUID station, boolean enabled) {
    private static final Codec<String> NAME = Codec.STRING.comapFlatMap(SpeakerGroup::readName, value -> value);
    public static final Codec<SpeakerGroup> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(SpeakerGroup::id),
            UUIDUtil.CODEC.fieldOf("owner").forGetter(SpeakerGroup::owner),
            NAME.fieldOf("name").forGetter(SpeakerGroup::name),
            UUIDUtil.CODEC.optionalFieldOf("station").forGetter(group -> Optional.ofNullable(group.station())),
            Codec.BOOL.fieldOf("enabled").forGetter(SpeakerGroup::enabled)
    ).apply(i, (id, owner, name, station, enabled) -> new SpeakerGroup(id, owner, name, station.orElse(null), enabled)));

    public SpeakerGroup {
        Objects.requireNonNull(id);
        Objects.requireNonNull(owner);
        name = readName(Objects.requireNonNull(name)).getOrThrow(IllegalArgumentException::new);
        enabled = enabled && station != null;
    }

    private static DataResult<String> readName(String input) {
        String name = input.strip();
        if (name.isEmpty() || name.length() > 48 || name.codePoints().anyMatch(c -> Character.isISOControl(c)
                || Character.getType(c) == Character.FORMAT || c == '\u00a7')) {
            return DataResult.error(() -> "Group names must contain 1 to 48 plain characters");
        }
        return DataResult.success(name);
    }
}
