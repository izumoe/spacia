package radio.spacia.client.audio;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.TagLoader;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BlockOcclusionTest {
    @BeforeAll
    static void bootstrapMinecraftAndLoadItsWoolTags() throws Exception {
        SharedConstants.tryDetectVersion(); Bootstrap.bootStrap();
        BuiltInRegistries.BLOCK.freeze();
        Map<TagKey<Block>, List<Holder<Block>>> tags = new HashMap<>();
        for (var tag : List.of(BlockTags.WOOL, BlockTags.WOOL_CARPETS)) {
            try (var reader = new InputStreamReader(BlockOcclusionTest.class.getResourceAsStream("/data/minecraft/tags/block/" + tag.location().getPath() + ".json"), StandardCharsets.UTF_8)) {
                var values = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("values");
                var blocks = new java.util.ArrayList<Holder<Block>>();
                for (var value : values) blocks.add(BuiltInRegistries.BLOCK.get(Identifier.parse(value.getAsString())).orElseThrow());
                tags.put(tag, blocks);
            }
        }
        BuiltInRegistries.BLOCK.prepareTagReload(new TagLoader.LoadResult<>(BuiltInRegistries.BLOCK.key(), tags)).apply();
    }

    @Test
    void fullWoolWallSilencesAllPathsIncludingWhenBehindStone() {
        var world = new TestBlocks();
        wall(world, 2, Blocks.STONE.defaultBlockState());
        assertEquals(0.35f, BlockOcclusion.sample(world, source(), listener(), false).gain(), 0.00001f);
        wall(world, 3, Blocks.RED_WOOL.defaultBlockState());
        assertEquals(0, BlockOcclusion.sample(world, source(), listener(), false).gain());
        assertEquals(0, BlockOcclusion.sample(world, source(), listener(), true).gain());
    }

    @Test
    void clearPathsAndActualCollisionShapesAllowOpenings() {
        var world = new TestBlocks();
        assertEquals(1, BlockOcclusion.sample(world, source(), listener(), false).gain());
        wall(world, 2, Blocks.WHITE_WOOL.defaultBlockState());
        world.blocks.remove(new BlockPos(2, 1, 0));
        assertTrue(BlockOcclusion.sample(world, source(), listener(), false).gain() > 0);
        wall(world, 2, Blocks.OAK_SLAB.defaultBlockState());
        assertTrue(BlockOcclusion.sample(world, source(), listener(), false).gain() > 0, "Rays above slab collision shape should pass");
    }

    @Test
    void distantSourcesDoNotScanTheWorld() {
        var world = new TestBlocks();
        assertEquals(1, BlockOcclusion.sample(world, source(), new Vec3(500, 1.5, 0.5), false).gain());
        assertEquals(0, world.reads);
    }

    @Test
    void everyWoolColorBlocksSoundAndPartialWoolShapesLeaveGaps() {
        var world = new TestBlocks();
        for (DyeColor color : DyeColor.values()) {
            wall(world, 2, BuiltInRegistries.BLOCK.get(Identifier.withDefaultNamespace(color.getName() + "_wool")).orElseThrow().value().defaultBlockState());
            assertEquals(0, BlockOcclusion.sample(world, source(), listener(), false).gain(), color.toString());
        }
        wall(world, 2, Blocks.BLUE_CARPET.defaultBlockState());
        float gain = BlockOcclusion.sample(world, new Vec3(0.5, 1.03125, 0.5), new Vec3(5.5, 1.03125, 0.5), false).gain();
        assertTrue(gain > 0 && gain < 1, "Wool carpet gaps should transmit only the unblocked paths");
    }

    @Test
    void openingADoorRestoresClearPaths() {
        var world = new TestBlocks();
        var door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.WEST);
        world.blocks.put(new BlockPos(2, 1, 0), door);
        assertEquals(0.35f, BlockOcclusion.sample(world, source(), listener(), false).gain(), 0.00001f);
        world.blocks.put(new BlockPos(2, 1, 0), door.setValue(DoorBlock.OPEN, true));
        assertEquals(1, BlockOcclusion.sample(world, source(), listener(), false).gain());
    }

    @Test
    void verticalPathsStillDetectWool() {
        var world = new TestBlocks();
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
            world.blocks.put(new BlockPos(x, 3, z), Blocks.BLACK_WOOL.defaultBlockState());
        }
        assertEquals(0, BlockOcclusion.sample(world, source(), new Vec3(0.5, 6.5, 0.5), false).gain());
    }

    private static Vec3 source() { return new Vec3(0.5, 1.5, 0.5); }
    private static Vec3 listener() { return new Vec3(5.5, 1.5, 0.5); }
    private static void wall(TestBlocks world, int x, BlockState state) {
        for (int y = 0; y < 4; y++) for (int z = -2; z <= 2; z++) world.blocks.put(new BlockPos(x, y, z), state);
    }

    /** Real Minecraft block states and voxel shapes in an in-memory block view. */
    private static final class TestBlocks implements BlockGetter {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        int reads;
        @Override public BlockState getBlockState(BlockPos pos) { reads++; return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return 384; }
        @Override public int getMinY() { return -64; }
    }
}
