package radio.spacia.radio;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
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
    private boolean redstone;
    private int volume = 100;
    private SpeakerChannel channel = SpeakerChannel.MONO;
    private ItemStack grille = ItemStack.EMPTY;

    public RadioBlockEntity(BlockPos pos, BlockState state) { super(RadioContent.RADIO_ENTITY, pos, state); }

    public UUID id() { return id; }
    void regenerateIdentity() { id = UUID.randomUUID(); setChanged(); }
    public UUID owner() { return owner; }
    public UUID station() { return station; }
    public UUID group() { return group; }
    public boolean enabled() { return enabled; }
    public boolean redstone() { return redstone; }
    public boolean powered() {
        return station != null && (redstone ? level != null && level.hasNeighborSignal(worldPosition) : enabled);
    }
    public int volume() { return volume; }
    public SpeakerChannel channel() { return channel; }
    public boolean hasGrille() { return !grille.isEmpty(); }
    public int grilleColor() {
        var colour = grille.get(DataComponents.DYED_COLOR);
        return colour == null ? 0x202020 : colour.rgb() & 0xffffff;
    }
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

    public void redstone(UUID player, boolean redstone) {
        if (!canEdit(player)) throw new SecurityException("Radio belongs to another player");
        this.redstone = redstone;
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

    /** The block owns one grille; callers keep ownership of the supplied stack. */
    public ItemStack replaceGrille(UUID player, ItemStack replacement) {
        if (!canEdit(player)) throw new SecurityException("Radio belongs to another player");
        if (!replacement.isEmpty() && !replacement.is(RadioContent.GRILLE_ITEM)) throw new IllegalArgumentException("Expected a speaker grille");
        ItemStack previous = grille;
        grille = replacement.copyWithCount(1);
        setChanged();
        if (level instanceof ServerLevel) {
            updateCoveredState();
            var state = getBlockState();
            level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_CLIENTS);
        }
        return previous;
    }

    private void updateCoveredState() {
        var state = getBlockState();
        if (state.getValue(RadioBlock.COVERED) != hasGrille()) {
            level.setBlock(worldPosition, state.setValue(RadioBlock.COVERED, hasGrille()), Block.UPDATE_ALL);
        }
    }

    private void changed() {
        setChanged();
        updatePower();
    }

    boolean updatePower() {
        boolean powered = powered();
        if (level instanceof ServerLevel) {
            var state = getBlockState();
            if (state.getValue(BlockStateProperties.LIT) != powered) {
                level.setBlock(worldPosition, state.setValue(BlockStateProperties.LIT, powered), 3);
            }
        }
        return powered;
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        int previousColour = grilleColor();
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
        redstone = input.getBooleanOr("redstone", false);
        grille = input.read("grille", ItemStack.OPTIONAL_CODEC).orElse(ItemStack.EMPTY);
        if (!grille.isEmpty()) grille = grille.is(RadioContent.GRILLE_ITEM) ? grille.copyWithCount(1) : ItemStack.EMPTY;
        if (registered) { updateCoveredState(); RadioGameplay.add(this); }
        else if (level != null && level.isClientSide() && previousColour != grilleColor()) {
            // A colour swap leaves the block state unchanged but still changes its baked vertex colours.
            var state = getBlockState();
            level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.store("radio", UUIDUtil.CODEC, id);
        output.storeNullable("owner", UUIDUtil.CODEC, owner);
        output.storeNullable("station", UUIDUtil.CODEC, station);
        output.storeNullable("group", UUIDUtil.CODEC, group);
        output.putBoolean("enabled", enabled);
        output.putBoolean("redstone", redstone);
        output.putInt("volume", volume);
        output.putInt("channel", channel.id());
        output.store("grille", ItemStack.OPTIONAL_CODEC, grille);
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return saveCustomOnly(registries); }

    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }

    @Override public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        super.preRemoveSideEffects(pos, state);
        if (level instanceof ServerLevel && !grille.isEmpty()) {
            ItemStack removed = grille; grille = ItemStack.EMPTY;
            Block.popResource(level, pos, removed);
        }
    }

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        // Redstone reads wait for the server tick; this chunk may still be loading.
        if (level instanceof ServerLevel) { updateCoveredState(); RadioGameplay.add(this); }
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
