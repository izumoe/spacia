package radio.spacia.radio;

import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;

/** Shared content objects; each loader registers them through its own registry lifecycle. */
public final class RadioContent {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("spatial_radio", "radio");
    public static final Identifier MULTIROOM_ID = Identifier.fromNamespaceAndPath("spatial_radio", "multiroom_speaker");
    public static final Identifier BOOKSHELF_ID = Identifier.fromNamespaceAndPath("spatial_radio", "bookshelf_speaker");
    public static final Identifier FLOORSTANDING_ID = Identifier.fromNamespaceAndPath("spatial_radio", "floorstanding_speaker");
    public static final Identifier WALL_ID = Identifier.fromNamespaceAndPath("spatial_radio", "wall_speaker");
    public static final Identifier HIFI_ID = Identifier.fromNamespaceAndPath("spatial_radio", "hifi_speaker");
    public static final Identifier GRILLE_ID = Identifier.fromNamespaceAndPath("spatial_radio", "speaker_grille");
    public static final Identifier STAND_ID = Identifier.fromNamespaceAndPath("spatial_radio", "speaker_stand");
    public static final RadioBlock RADIO = speaker(ID, RadioKind.RADIO);
    public static final RadioBlock MULTIROOM = speaker(MULTIROOM_ID, RadioKind.MULTIROOM);
    public static final RadioBlock BOOKSHELF = speaker(BOOKSHELF_ID, RadioKind.BOOKSHELF);
    public static final RadioBlock FLOORSTANDING = speaker(FLOORSTANDING_ID, RadioKind.FLOORSTANDING);
    public static final RadioBlock WALL = speaker(WALL_ID, RadioKind.WALL);
    public static final RadioBlock HIFI = speaker(HIFI_ID, RadioKind.HIFI);
    public static final Block STAND = new SpeakerStandBlock(BlockBehaviour.Properties.of()
            .setId(ResourceKey.create(Registries.BLOCK, STAND_ID)).strength(1.5f).sound(SoundType.METAL).noOcclusion());
    public static final BlockItem RADIO_ITEM = item(ID, RADIO);
    public static final BlockItem MULTIROOM_ITEM = item(MULTIROOM_ID, MULTIROOM);
    public static final BlockItem BOOKSHELF_ITEM = item(BOOKSHELF_ID, BOOKSHELF);
    public static final BlockItem FLOORSTANDING_ITEM = item(FLOORSTANDING_ID, FLOORSTANDING);
    public static final BlockItem WALL_ITEM = item(WALL_ID, WALL);
    public static final BlockItem HIFI_ITEM = item(HIFI_ID, HIFI);
    public static final Item GRILLE_ITEM = new SpeakerGrilleItem(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, GRILLE_ID)));
    public static final BlockItem STAND_ITEM = item(STAND_ID, STAND);
    public static final BlockEntityType<RadioBlockEntity> RADIO_ENTITY = new BlockEntityType<>(RadioBlockEntity::new,
            Set.of(RADIO, MULTIROOM, BOOKSHELF, FLOORSTANDING, WALL, HIFI));

    private static RadioBlock speaker(Identifier id, RadioKind kind) {
        var properties = BlockBehaviour.Properties.of().setId(ResourceKey.create(Registries.BLOCK, id))
                .strength(1.5f).sound(kind == RadioKind.MULTIROOM ? SoundType.METAL : SoundType.WOOD)
                .noOcclusion().pushReaction(PushReaction.IMMOVEABLE);
        return kind == RadioKind.WALL ? new WallSpeakerBlock(properties) : new RadioBlock(properties, kind);
    }

    private static BlockItem item(Identifier id, Block block) {
        return new BlockItem(block, new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id)).useBlockDescriptionPrefix());
    }

    private RadioContent() {}
}
