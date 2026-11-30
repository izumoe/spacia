package radio.spacia.radio;

import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;

/** Shared content objects; each loader registers them through its own registry lifecycle. */
public final class RadioContent {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("spatial_radio", "radio");
    public static final RadioBlock RADIO = new RadioBlock(BlockBehaviour.Properties.of()
            .setId(ResourceKey.create(Registries.BLOCK, ID)).strength(1.5f).sound(SoundType.WOOD)
            .noOcclusion().pushReaction(PushReaction.IMMOVEABLE));
    public static final BlockItem RADIO_ITEM = new BlockItem(RADIO, new Item.Properties()
            .setId(ResourceKey.create(Registries.ITEM, ID)).useBlockDescriptionPrefix());
    public static final BlockEntityType<RadioBlockEntity> RADIO_ENTITY = new BlockEntityType<>(RadioBlockEntity::new, Set.of(RADIO));

    private RadioContent() {}
}
