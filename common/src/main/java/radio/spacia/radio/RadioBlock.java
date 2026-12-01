package radio.spacia.radio;

import com.mojang.serialization.MapCodec;
import java.util.Map;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.RotationSegment;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

public class RadioBlock extends BaseEntityBlock {
    public static final BooleanProperty COVERED = BooleanProperty.create("covered");
    private static final Map<RadioKind, VoxelShape[]> SHAPES = Map.of(
            RadioKind.RADIO, rotations(Shapes.or(Block.box(2, 0, 3, 14, 10, 13),
                    Block.box(5, 10, 6, 11, 13, 10), Block.box(12, 10, 9, 13, 16, 10))),
            RadioKind.MULTIROOM, rotations(Shapes.or(Block.box(4, 1, 4, 12, 9, 12), Block.box(5, 0, 5, 11, 1, 11))),
            RadioKind.BOOKSHELF, rotations(Block.box(3, 0, 3, 13, 12, 13)),
            RadioKind.FLOORSTANDING, rotations(Shapes.or(Block.box(4, 1, 4, 12, 16, 12), Block.box(3, 0, 3, 13, 1, 13))),
            RadioKind.HIFI, rotations(Shapes.or(Block.box(4, 1, 3.25, 12, 16, 12), Block.box(3, 0, 3, 13, 1, 13))));
    private final RadioKind kind;
    // Registry entries keep their speaker kind and concrete mounting behaviour when decoded.
    private final MapCodec<RadioBlock> codec = MapCodec.unit(this);

    public RadioBlock(BlockBehaviour.Properties properties, RadioKind kind) {
        super(properties);
        this.kind = Objects.requireNonNull(kind);
        registerDefaultState(stateDefinition.any().setValue(BlockStateProperties.ROTATION_16, 0)
                .setValue(BlockStateProperties.LIT, false).setValue(COVERED, false));
    }

    public RadioKind kind() { return kind; }

    @Override
    protected MapCodec<RadioBlock> codec() { return codec; }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.ROTATION_16, BlockStateProperties.LIT, COVERED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(BlockStateProperties.ROTATION_16, RotationSegment.convertToSegment(context.getRotation()));
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(BlockStateProperties.ROTATION_16, rotation.rotate(state.getValue(BlockStateProperties.ROTATION_16), 16));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(BlockStateProperties.ROTATION_16, mirror.mirror(state.getValue(BlockStateProperties.ROTATION_16), 16));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(kind)[state.getValue(BlockStateProperties.ROTATION_16)];
    }

    /** Intermediate collision boxes conservatively enclose each angled cabinet part. */
    static VoxelShape[] rotations(VoxelShape north) {
        var result = new VoxelShape[16];
        var cardinals = Shapes.rotateHorizontal(north);
        result[0] = cardinals.get(Direction.NORTH);
        result[4] = cardinals.get(Direction.EAST);
        result[8] = cardinals.get(Direction.SOUTH);
        result[12] = cardinals.get(Direction.WEST);
        var boxes = north.toAabbs();
        for (int rotation = 1; rotation < 16; rotation++) {
            if (result[rotation] != null) continue;
            double angle = Math.toRadians(rotation * 22.5);
            double cos = Math.cos(angle), sin = Math.sin(angle);
            VoxelShape shape = Shapes.empty();
            for (var box : boxes) {
                double x = (box.minX + box.maxX) / 2 - 0.5, z = (box.minZ + box.maxZ) / 2 - 0.5;
                double centerX = 0.5 + x * cos - z * sin, centerZ = 0.5 + x * sin + z * cos;
                double halfX = (box.maxX - box.minX) / 2, halfZ = (box.maxZ - box.minZ) / 2;
                double extentX = Math.abs(cos) * halfX + Math.abs(sin) * halfZ;
                double extentZ = Math.abs(sin) * halfX + Math.abs(cos) * halfZ;
                shape = Shapes.or(shape, Shapes.box(centerX - extentX, box.minY, centerZ - extentZ,
                        centerX + extentX, box.maxY, centerZ + extentZ));
            }
            result[rotation] = shape.optimize();
        }
        return result;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new RadioBlockEntity(pos, state); }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, @Nullable Orientation orientation, boolean movedByPiston) {
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof RadioBlockEntity radio) radio.updatePower();
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity by, ItemStack stack) {
        super.setPlacedBy(level, pos, state, by, stack);
        if (by instanceof ServerPlayer player && level.getBlockEntity(pos) instanceof RadioBlockEntity radio) radio.claim(player.getUUID());
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
            InteractionHand hand, BlockHitResult hit) {
        return stack.is(RadioContent.GRILLE_ITEM) ? InteractionResult.PASS : super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer serverPlayer && level.getBlockEntity(pos) instanceof RadioBlockEntity radio) {
            radio.claim(player.getUUID());
            if (player.isShiftKeyDown() && player.getMainHandItem().isEmpty() && radio.hasGrille()) {
                if (!radio.canEdit(player.getUUID())) return InteractionResult.FAIL;
                player.getInventory().placeItemBackInInventory(radio.replaceGrille(player.getUUID(), ItemStack.EMPTY));
                return InteractionResult.SUCCESS;
            }
            RadioGameplay.open(serverPlayer, radio);
        }
        return InteractionResult.SUCCESS;
    }
}
