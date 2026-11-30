package radio.spacia.radio;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public final class RadioBlockEntity extends BlockEntity {
    private UUID id = UUID.randomUUID();
    private UUID owner;
    private UUID station;
    private UUID group;
    private boolean enabled;
    private int volume = 100;
    private SpeakerChannel channel = SpeakerChannel.MONO;

    public RadioBlockEntity(BlockPos pos, BlockState state) { super(RadioContent.RADIO_ENTITY, pos, state); }

    public UUID id() { return id; }
    void regenerateIdentity() { id = UUID.randomUUID(); setChanged(); }
    public UUID owner() { return owner; }
    public UUID station() { return station; }
    public UUID group() { return group; }
    public boolean enabled() { return enabled; }
    public int volume() { return volume; }
    public SpeakerChannel channel() { return channel; }
    public boolean canEdit(UUID player) { return owner != null && owner.equals(player); }

    public void claim(UUID player) {
        if (owner != null) return;
        owner = Objects.requireNonNull(player);
        setChanged();
    }

    public void configure(UUID player, UUID station, boolean enabled, int volume) {
        if (!canEdit(player)) throw new SecurityException("Radio belongs to another player");
        if (volume < 0 || volume > 100) throw new IllegalArgumentException("Invalid radio volume");
        this.station = station;
        this.enabled = station != null && enabled;
        this.volume = volume;
        changed();
    }

    public void clearStation() {
        if (station == null && !enabled) return;
        station = null;
        enabled = false;
        changed();
    }

    public void link(UUID player, UUID group) {
        if (!canEdit(player)) throw new SecurityException("Radio belongs to another player");
        this.group = group; setChanged();
    }

    public void channel(UUID player, SpeakerChannel channel) {
        if (!canEdit(player)) throw new SecurityException("Radio belongs to another player");
        this.channel = Objects.requireNonNull(channel);
        setChanged();
    }

    private void changed() {
        setChanged();
        if (level instanceof ServerLevel && getBlockState().getValue(BlockStateProperties.LIT) != enabled) {
            level.setBlock(worldPosition, getBlockState().setValue(BlockStateProperties.LIT, enabled), 3);
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        boolean registered = level instanceof ServerLevel && !isRemoved();
        if (registered) RadioGameplay.remove(this);
        super.loadAdditional(input);
        id = input.read("radio", UUIDUtil.CODEC).orElseGet(UUID::randomUUID);
        owner = input.read("owner", UUIDUtil.CODEC).orElse(null);
        station = input.read("station", UUIDUtil.CODEC).orElse(null);
        group = input.read("group", UUIDUtil.CODEC).orElse(null);
        int savedVolume = input.getIntOr("volume", 100);
        volume = savedVolume >= 0 && savedVolume <= 100 ? savedVolume : 100;
        try { channel = SpeakerChannel.fromId(input.getIntOr("channel", 0)); }
        catch (IllegalArgumentException invalidChannel) { channel = SpeakerChannel.MONO; }
        enabled = owner != null && station != null && input.getBooleanOr("enabled", false);
        if (registered) RadioGameplay.add(this);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.store("radio", UUIDUtil.CODEC, id);
        output.storeNullable("owner", UUIDUtil.CODEC, owner);
        output.storeNullable("station", UUIDUtil.CODEC, station);
        output.storeNullable("group", UUIDUtil.CODEC, group);
        output.putBoolean("enabled", enabled);
        output.putInt("volume", volume);
        output.putInt("channel", channel.id());
    }

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        if (level instanceof ServerLevel) RadioGameplay.add(this);
    }

    @Override
    public void clearRemoved() {
        super.clearRemoved();
        if (level instanceof ServerLevel) RadioGameplay.add(this);
    }

    @Override
    public void setRemoved() {
        if (level instanceof ServerLevel) RadioGameplay.remove(this);
        super.setRemoved();
    }
}
