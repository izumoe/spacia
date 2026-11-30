package radio.spacia.radio;

import java.util.EnumMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

public final class WallSpeakerBlock extends RadioBlock {
    public static final IntegerProperty TILT = IntegerProperty.create("tilt", 0, 4);
    private static final Map<Direction, VoxelShape[]> SHAPES = shapes();

    public WallSpeakerBlock(BlockBehaviour.Properties properties) {
        super(properties, RadioKind.WALL);
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH).setValue(TILT, 2));
    }

    /** Blockstate indices are unsigned; aiming steps are signed around the level position. */
    public static int tilt(BlockState state) { return state.getValue(TILT) - 2; }

    private static Map<Direction, VoxelShape[]> shapes() {
        var cabinet = new VoxelShape[80];
        double half = 4.5 / 16;
        for (int tilt = -2; tilt <= 2; tilt++) for (int yaw = 0; yaw < 16; yaw++) {
            double pitch = tilt * Math.PI / 8, angle = yaw * Math.PI / 8;
            double sinPitch = Math.sin(pitch), cosPitch = Math.cos(pitch), sinYaw = Math.sin(angle), cosYaw = Math.cos(angle);
            double x = half * (Math.abs(cosYaw) + Math.abs(sinYaw * sinPitch) + Math.abs(sinYaw * cosPitch));
            double y = half * (Math.abs(cosPitch) + Math.abs(sinPitch));
            double z = half * (Math.abs(sinYaw) + Math.abs(cosYaw * sinPitch) + Math.abs(cosYaw * cosPitch));
            cabinet[(tilt + 2) * 16 + yaw] = Shapes.box(0.5 - x, 0.5 - y, 0.5 - z, 0.5 + x, 0.5 + y, 0.5 + z);
        }
        var brackets = Shapes.rotateHorizontal(Shapes.or(Block.box(5, 4, 15, 11, 12, 16), Block.box(7, 7, 12, 9, 9, 15)));
        var result = new EnumMap<Direction, VoxelShape[]>(Direction.class);
        brackets.forEach((facing, bracket) -> {
            var angles = new VoxelShape[cabinet.length];
            for (int orientation = 0; orientation < angles.length; orientation++) angles[orientation] = Shapes.or(cabinet[orientation], bracket).optimize();
            result.put(facing, angles);
        });
        return Map.copyOf(result);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(BlockStateProperties.HORIZONTAL_FACING, TILT);
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction facing = context.getClickedFace();
        if (!facing.getAxis().isHorizontal()) return null;
        int tilt = context.getPlayer() == null ? 0 : Math.clamp(Math.round(context.getPlayer().getXRot() / 22.5f), -2, 2);
        var state = super.getStateForPlacement(context).setValue(BlockStateProperties.HORIZONTAL_FACING, facing).setValue(TILT, tilt + 2);
        return state.canSurvive(context.getLevel(), context.getClickedPos()) ? state : null;
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        BlockPos support = pos.relative(facing.getOpposite());
        return level.getBlockState(support).isFaceSturdy(level, support, facing);
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos,
            Direction directionToNeighbour, BlockPos neighbourPos, BlockState neighbourState, RandomSource random) {
        return directionToNeighbour.getOpposite() == state.getValue(BlockStateProperties.HORIZONTAL_FACING)
                && !state.canSurvive(level, pos) ? Blocks.AIR.defaultBlockState() : state;
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return super.rotate(state, rotation).setValue(BlockStateProperties.HORIZONTAL_FACING,
                rotation.rotate(state.getValue(BlockStateProperties.HORIZONTAL_FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        return super.mirror(state, mirror).setValue(BlockStateProperties.HORIZONTAL_FACING, mirror.getRotation(facing).rotate(facing));
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(BlockStateProperties.HORIZONTAL_FACING))[state.getValue(TILT) * 16
                + state.getValue(BlockStateProperties.ROTATION_16)];
    }
}
