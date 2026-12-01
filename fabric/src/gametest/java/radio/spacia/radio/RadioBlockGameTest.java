package radio.spacia.radio;

import radio.spacia.GameTestNetwork;
import com.mojang.serialization.JsonOps;
import java.util.UUID;
import java.util.Arrays;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import radio.spacia.station.StationCatalog;

/** Runs with the loader's real content registration and world registries. */
public final class RadioBlockGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            world.getServer().runOnServer(server -> {
                recipeAdvancements(server);
                blockCodecs();
                ownership();
                persistence(server.registryAccess());
                volumeAndStationRemoval();
                defaults(server.registryAccess());
                orientation();
                variants(server);
                wallSpeaker(server);
                var level = server.overworld();
                var pos = new BlockPos(0, 100, 0);
                level.setBlock(pos, RadioContent.RADIO.defaultBlockState(), 3);
                var placed = (RadioBlockEntity)level.getBlockEntity(pos);
                UUID owner = UUID.randomUUID();
                placed.claim(owner);
                placed.configure(owner, UUID.randomUUID(), true, 100);
                check(level.getBlockState(pos).getValue(BlockStateProperties.LIT), "Powered radio did not light");
                placed.clearStation();
                check(!level.getBlockState(pos).getValue(BlockStateProperties.LIT), "Clearing the station left the radio lit");
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                check(placed.isRemoved(), "Breaking the radio did not remove its block entity");
            });
            world.getServer().runCommand("setblock 0 100 0 spatial_radio:radio");
            world.getServer().runOnServer(server -> {
                var radio = (RadioBlockEntity)server.overworld().getBlockEntity(new BlockPos(0, 100, 0));
                UUID owner = server.getPlayerList().getPlayers().getFirst().getUUID();
                var station = StationCatalog.get(server).create(owner, "Clone test", "https://example.com/radio.mp3", false);
                radio.claim(owner); radio.configure(owner, station.id(), false, 37);
            });
            world.getServer().runCommand("clone 0 100 0 0 100 0 2 100 0");
            world.getServer().runOnServer(server -> {
                var original = (RadioBlockEntity)server.overworld().getBlockEntity(new BlockPos(0, 100, 0));
                var copied = (RadioBlockEntity)server.overworld().getBlockEntity(new BlockPos(2, 100, 0));
                check(!original.id().equals(copied.id()), "Cloned radios shared a playback identity");
                check(original.owner().equals(copied.owner()) && original.station().equals(copied.station()) && copied.volume() == 37,
                        "Cloning did not preserve radio settings");
            });
            world.getServer().runCommand("fill -7 100 -10 10 100 4 minecraft:stone");
            world.getServer().runCommand("fill -7 101 -3 10 104 3 minecraft:air");
            world.getServer().runCommand("setblock -3 101 0 spatial_radio:radio[rotation=1]");
            world.getServer().runCommand("setblock 0 101 0 spatial_radio:multiroom_speaker[rotation=1]");
            world.getServer().runCommand("setblock 3 101 0 spatial_radio:speaker_stand");
            world.getServer().runCommand("setblock 3 102 0 spatial_radio:bookshelf_speaker[rotation=15]");
            world.getServer().runCommand("setblock 6 101 0 spatial_radio:floorstanding_speaker[rotation=15]");
            world.getServer().runCommand("fill -2 102 3 5 104 3 minecraft:stone");
            world.getServer().runCommand("setblock -1 103 2 spatial_radio:wall_speaker[facing=north,rotation=1]");
            world.getServer().runCommand("setblock 4 103 2 spatial_radio:wall_speaker[facing=north,rotation=15]");
            world.getServer().runCommand("tp @p 1.5 101 -7.5 0 8");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitTicks(20);
            context.takeScreenshot("speaker-angles");
        }
        context.waitFor(client -> Thread.getAllStackTraces().keySet().stream()
                .noneMatch(thread -> thread.isAlive() && thread.getName().equals("Spatial Radio stations")), 200);
        radio.spacia.GameTestCompletion.passed(getClass());
    }

    private static void recipeAdvancements(MinecraftServer server) {
        for (String name : new String[]{"radio", "multiroom_speaker", "bookshelf_speaker", "floorstanding_speaker",
                "wall_speaker", "hifi_speaker", "speaker_stand", "speaker_grille"}) {
            var id = Identifier.fromNamespaceAndPath("spatial_radio", "recipes/" + name);
            check(server.getAdvancements().get(id) != null, "Missing recipe unlock advancement: " + id);
        }
    }

    private static void ownership() {
        var radio = radio();
        UUID owner = UUID.randomUUID(), other = UUID.randomUUID(), station = UUID.randomUUID();
        check(radio.owner() == null && radio.station() == null && !radio.enabled() && radio.volume() == 100, "Unexpected radio defaults");
        rejects(SecurityException.class, () -> radio.configure(owner, station, true, 70));
        radio.claim(owner);
        radio.claim(other);
        check(owner.equals(radio.owner()) && radio.canEdit(owner) && !radio.canEdit(other), "Radio ownership could be taken");
        rejects(SecurityException.class, () -> radio.configure(other, station, true, 50));
        radio.configure(owner, station, true, 70);
        check(station.equals(radio.station()) && radio.enabled() && radio.volume() == 70, "Owner could not configure radio");
    }

    private static void persistence(HolderLookup.Provider registries) {
        var radio = radio();
        UUID owner = UUID.randomUUID(), station = UUID.randomUUID();
        radio.claim(owner);
        radio.configure(owner, station, true, 42);
        var saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, registries);
        radio.saveAdditional(saved);
        var loaded = radio();
        loaded.loadAdditional(TagValueInput.create(ProblemReporter.DISCARDING, registries, saved.buildResult()));
        check(radio.id().equals(loaded.id()), "Radio identity was not saved");
        check(owner.equals(loaded.owner()) && station.equals(loaded.station()), "Ownership or station was not saved");
        check(loaded.enabled() && loaded.volume() == 42, "Power or volume was not saved");
        check(!radio.id().equals(radio().id()), "Fresh radios shared an identity");
    }

    private static void blockCodecs() {
        for (var block : new RadioBlock[]{RadioContent.RADIO, RadioContent.MULTIROOM, RadioContent.BOOKSHELF,
                RadioContent.FLOORSTANDING, RadioContent.WALL, RadioContent.HIFI}) {
            var codec = block.codec().codec();
            var encoded = codec.encodeStart(JsonOps.INSTANCE, block).getOrThrow();
            var decoded = codec.parse(JsonOps.INSTANCE, encoded).getOrThrow();
            check(decoded == block, "Block codec did not preserve the registered speaker");
            check(decoded.kind() == block.kind(), "Block codec changed the speaker kind");
            if (block.kind() == RadioKind.WALL) {
                check(decoded instanceof WallSpeakerBlock, "Block codec lost the wall speaker subclass");
                check(decoded.defaultBlockState().hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                        && decoded.defaultBlockState().hasProperty(WallSpeakerBlock.TILT), "Block codec lost wall mounting or tilt");
            }
        }
    }

    private static void volumeAndStationRemoval() {
        var radio = radio();
        UUID owner = UUID.randomUUID(), station = UUID.randomUUID();
        radio.claim(owner);
        radio.configure(owner, station, true, 60);
        for (int volume : new int[]{-1, 101, Integer.MAX_VALUE}) {
            rejects(IllegalArgumentException.class, () -> radio.configure(owner, null, false, volume));
            check(station.equals(radio.station()) && radio.enabled() && radio.volume() == 60, "Invalid volume changed radio settings");
        }
        radio.configure(owner, station, true, 0);
        check(radio.volume() == 0, "Zero volume was rejected");
        radio.configure(owner, station, true, 100);
        radio.clearStation();
        check(radio.station() == null && !radio.enabled(), "Clearing the station left playback enabled");
    }

    private static void defaults(HolderLookup.Provider registries) {
        var radio = radio();
        var tag = new CompoundTag();
        tag.putInt("volume", -500);
        tag.putBoolean("enabled", true);
        radio.loadAdditional(TagValueInput.create(ProblemReporter.DISCARDING, registries, tag));
        check(radio.id() != null && radio.owner() == null && radio.station() == null, "Missing fields did not use safe defaults");
        check(!radio.enabled() && radio.volume() == 100, "Invalid saved settings enabled an unconfigured radio");
        check(!RadioContent.RADIO.defaultBlockState().getValue(BlockStateProperties.LIT), "Fresh radio was lit");
    }

    private static void orientation() {
        for (var block : new RadioBlock[]{RadioContent.RADIO, RadioContent.MULTIROOM, RadioContent.BOOKSHELF, RadioContent.FLOORSTANDING}) {
            check(block.defaultBlockState().getValue(BlockStateProperties.ROTATION_16) == 0, "Default speaker rotation changed");
            for (int rotation = 0; rotation < 16; rotation++) {
                var state = block.defaultBlockState().setValue(BlockStateProperties.ROTATION_16, rotation).setValue(BlockStateProperties.LIT, true);
                check(state.rotate(Rotation.CLOCKWISE_90).getValue(BlockStateProperties.ROTATION_16) == (rotation + 4) % 16, "Quarter-turn rotation failed");
                check(state.rotate(Rotation.CLOCKWISE_180).getValue(BlockStateProperties.ROTATION_16) == (rotation + 8) % 16, "Half-turn rotation failed");
                check(state.rotate(Rotation.COUNTERCLOCKWISE_90).getValue(BlockStateProperties.ROTATION_16) == (rotation + 12) % 16, "Counterclockwise rotation failed");
                check(state.mirror(Mirror.LEFT_RIGHT).getValue(BlockStateProperties.ROTATION_16) == (24 - rotation) % 16, "Left-right speaker mirror failed");
                check(state.mirror(Mirror.FRONT_BACK).getValue(BlockStateProperties.ROTATION_16) == (16 - rotation) % 16, "Front-back speaker mirror failed");
                check(state.rotate(Rotation.CLOCKWISE_90).getValue(BlockStateProperties.LIT), "Rotation changed the speaker power");
            }
        }
    }

    private static void variants(MinecraftServer server) {
        var level = server.overworld();
        var player = server.getPlayerList().getPlayers().getFirst();
        RadioBlock[] blocks = {RadioContent.RADIO, RadioContent.MULTIROOM, RadioContent.BOOKSHELF, RadioContent.FLOORSTANDING};
        BlockItem[] items = {RadioContent.RADIO_ITEM, RadioContent.MULTIROOM_ITEM, RadioContent.BOOKSHELF_ITEM, RadioContent.FLOORSTANDING_ITEM};
        RadioKind[] kinds = {RadioKind.RADIO, RadioKind.MULTIROOM, RadioKind.BOOKSHELF, RadioKind.FLOORSTANDING};
        for (int i = 0; i < blocks.length; i++) {
            var block = blocks[i];
            check(block.kind() == kinds[i], "Speaker kind was lost");
            check(block.kind().directional() == (kinds[i] != RadioKind.MULTIROOM), "Unexpected speaker directivity");
            check(block.kind().sourceHeight() > 0 && block.kind().sourceHeight() <= 1, "Source outside the speaker block");
            var pos = new BlockPos(i * 2, 100, 4);
            level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
            float previousYaw = player.getYRot();
            for (int rotation = 0; rotation < 16; rotation++) {
                player.setYRot(rotation * 22.5f);
                var placement = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(items[i]),
                        new BlockHitResult(Vec3.atCenterOf(pos.below()).add(0, 0.5, 0), Direction.UP, pos.below(), false));
                check(items[i].place(placement).consumesAction(), "Speaker item could not be placed");
                var state = level.getBlockState(pos);
                check(state.is(block) && state.getValue(BlockStateProperties.ROTATION_16) == rotation, "Speaker did not follow head-style placement");
                check(level.getBlockEntity(pos) instanceof RadioBlockEntity, "Speaker lacks its radio block entity");
                var entity = (RadioBlockEntity)level.getBlockEntity(pos);
                check(entity.canEdit(player.getUUID()), "Placed speaker did not acquire its owner");
                var shape = state.getShape(level, pos);
                check(shape.min(Direction.Axis.X) >= 0 && shape.max(Direction.Axis.X) <= 1
                        && shape.min(Direction.Axis.Z) >= 0 && shape.max(Direction.Axis.Z) <= 1
                        && shape.max(Direction.Axis.Y) <= 1, "Angled speaker shape exceeds its block");
                var drops = Block.getDrops(state, level, pos, entity);
                check(drops.size() == 1 && drops.getFirst().is(items[i]), "Speaker drops the wrong item");
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
            player.setYRot(previousYaw);
            level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), 3);
        }
        var stand = new BlockPos(0, 100, 6);
        level.setBlock(stand.below(), Blocks.STONE.defaultBlockState(), 3);
        var standPlacement = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(RadioContent.STAND_ITEM),
                new BlockHitResult(Vec3.atCenterOf(stand.below()).add(0, 0.5, 0), Direction.UP, stand.below(), false));
        check(RadioContent.STAND_ITEM.place(standPlacement).consumesAction(), "Stand could not be placed");
        check(level.getBlockEntity(stand) == null && Block.canSupportCenter(level, stand, Direction.UP), "Stand did not provide a speaker support");
        var speakerPlacement = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(RadioContent.BOOKSHELF_ITEM),
                new BlockHitResult(Vec3.atCenterOf(stand).add(0, 0.5, 0), Direction.UP, stand, false));
        check(RadioContent.BOOKSHELF_ITEM.place(speakerPlacement).consumesAction(), "Bookshelf speaker could not be placed on the stand");
        check(level.getBlockState(stand.above()).is(RadioContent.BOOKSHELF), "Stand-mounted speaker replaced the stand");
        var standDrops = Block.getDrops(level.getBlockState(stand), level, stand, null);
        check(standDrops.size() == 1 && standDrops.getFirst().is(RadioContent.STAND_ITEM), "Stand drops the wrong item");
        level.setBlock(stand.above(), Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(stand, Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(stand.below(), Blocks.AIR.defaultBlockState(), 3);

        recipe(server, "radio", RadioContent.RADIO_ITEM, Items.AIR, Items.IRON_INGOT, Items.AIR,
                Items.OAK_PLANKS, Items.NOTE_BLOCK, Items.OAK_PLANKS, Items.OAK_PLANKS, Items.OAK_PLANKS, Items.OAK_PLANKS);
        recipe(server, "multiroom_speaker", RadioContent.MULTIROOM_ITEM, Items.AIR, Items.IRON_INGOT, Items.AIR,
                Items.IRON_INGOT, Items.NOTE_BLOCK, Items.IRON_INGOT, Items.AIR, Items.REDSTONE, Items.AIR);
        recipe(server, "bookshelf_speaker", RadioContent.BOOKSHELF_ITEM, Items.OAK_PLANKS, Items.OAK_PLANKS, Items.OAK_PLANKS,
                Items.OAK_PLANKS, Items.NOTE_BLOCK, Items.OAK_PLANKS, Items.OAK_PLANKS, Items.OAK_PLANKS, Items.OAK_PLANKS);
        recipe(server, "floorstanding_speaker", RadioContent.FLOORSTANDING_ITEM, Items.OAK_PLANKS, Items.NOTE_BLOCK, Items.OAK_PLANKS,
                Items.OAK_PLANKS, Items.NOTE_BLOCK, Items.OAK_PLANKS, Items.OAK_PLANKS, Items.OAK_PLANKS, Items.OAK_PLANKS);
        recipe(server, "speaker_stand", RadioContent.STAND_ITEM, Items.AIR, Items.IRON_INGOT, Items.AIR,
                Items.AIR, Items.IRON_INGOT, Items.AIR, Items.IRON_INGOT, Items.IRON_INGOT, Items.IRON_INGOT);
    }

    private static void recipe(MinecraftServer server, String name, Item expected, Item... ingredients) {
        var id = ResourceKey.create(Registries.RECIPE, Identifier.fromNamespaceAndPath("spatial_radio", name));
        var recipe = server.getRecipeManager().byKey(id).orElseThrow().value();
        check(recipe instanceof ShapedRecipe, "Missing shaped recipe for " + name);
        var input = CraftingInput.of(3, 3, Arrays.stream(ingredients).map(ItemStack::new).toList());
        check(((ShapedRecipe)recipe).matches(input, server.overworld()), "Crafting ingredients did not match " + name);
        check(((ShapedRecipe)recipe).assemble(input).is(expected), "Crafting produced the wrong " + name);
    }

    private static void wallSpeaker(MinecraftServer server) {
        var level = server.overworld();
        var player = server.getPlayerList().getPlayers().getFirst();
        var pos = new BlockPos(10, 102, 4);
        var block = RadioContent.WALL;
        check(block.kind() == RadioKind.WALL && block.kind().directional(), "Wall speaker must be directional");
        float previousYaw = player.getYRot();
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            var support = pos.relative(facing.getOpposite());
            level.setBlock(support, Blocks.STONE.defaultBlockState(), 3);
            for (int rotation = 0; rotation < 16; rotation++) {
                player.setYRot(rotation * 22.5f);
                var placement = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(RadioContent.WALL_ITEM),
                        new BlockHitResult(Vec3.atCenterOf(support).add(facing.getStepX() * 0.5, 0, facing.getStepZ() * 0.5), facing, support, false));
                check(RadioContent.WALL_ITEM.place(placement).consumesAction(), "Wall speaker could not attach to " + facing);
                var state = level.getBlockState(pos);
                check(state.is(block) && state.getValue(BlockStateProperties.HORIZONTAL_FACING) == facing, "Wall speaker attached to the wrong wall");
                check(state.getValue(BlockStateProperties.ROTATION_16) == rotation, "Wall cabinet lost head-style aiming");
                check(((RadioBlockEntity)level.getBlockEntity(pos)).canEdit(player.getUUID()), "Wall speaker lost placement ownership");
                var shape = state.getShape(level, pos);
                check(shape.min(Direction.Axis.X) >= 0 && shape.max(Direction.Axis.X) <= 1
                        && shape.min(Direction.Axis.Y) >= 0 && shape.max(Direction.Axis.Y) <= 1
                        && shape.min(Direction.Axis.Z) >= 0 && shape.max(Direction.Axis.Z) <= 1, "Wall cabinet clips into an adjacent block");
                var attachment = facing.getOpposite();
                double edge = attachment.getAxisDirection() == Direction.AxisDirection.POSITIVE
                        ? shape.max(attachment.getAxis()) : shape.min(attachment.getAxis());
                check(edge == (attachment.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0), "Wall bracket does not reach its support");
                for (Rotation turn : Rotation.values()) {
                    var turned = state.rotate(turn);
                    check(turned.getValue(BlockStateProperties.HORIZONTAL_FACING) == turn.rotate(facing), "Rotating the wall speaker lost its support direction");
                    check(turned.getValue(BlockStateProperties.ROTATION_16) == turn.rotate(rotation, 16), "Rotating the wall cabinet lost its yaw");
                }
                for (Mirror mirror : Mirror.values()) {
                    var mirrored = state.mirror(mirror);
                    check(mirrored.getValue(BlockStateProperties.HORIZONTAL_FACING) == mirror.getRotation(facing).rotate(facing), "Mirroring the wall speaker lost its support direction");
                    check(mirrored.getValue(BlockStateProperties.ROTATION_16) == mirror.mirror(rotation, 16), "Mirroring the wall cabinet lost its yaw");
                }
                var drops = Block.getDrops(state, level, pos, level.getBlockEntity(pos));
                check(drops.size() == 1 && drops.getFirst().is(RadioContent.WALL_ITEM), "Wall speaker drops the wrong item");
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
            level.setBlock(pos, block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, facing), 3);
            var entity = level.getBlockEntity(pos);
            level.setBlock(support, Blocks.AIR.defaultBlockState(), 3);
            check(level.getBlockState(pos).isAir() && entity.isRemoved(), "Unsupported wall speaker remained active");
            var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(0.5));
            check(drops.size() == 1 && drops.getFirst().getItem().is(RadioContent.WALL_ITEM), "Removing the support did not drop one wall speaker");
            drops.forEach(ItemEntity::discard);
        }
        player.setYRot(previousYaw);
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        var floorPlacement = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(RadioContent.WALL_ITEM),
                new BlockHitResult(Vec3.atCenterOf(pos.below()).add(0, 0.5, 0), Direction.UP, pos.below(), false));
        check(!RadioContent.WALL_ITEM.place(floorPlacement).consumesAction(), "Wall speaker attached to the floor");
        level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(pos.above(), Blocks.STONE.defaultBlockState(), 3);
        var ceilingPlacement = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(RadioContent.WALL_ITEM),
                new BlockHitResult(Vec3.atCenterOf(pos.above()).add(0, -0.5, 0), Direction.DOWN, pos.above(), false));
        check(!RadioContent.WALL_ITEM.place(ceilingPlacement).consumesAction(), "Wall speaker attached to the ceiling");
        level.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), 3);
        var support = pos.south();
        level.setBlock(support, Blocks.STONE_SLAB.defaultBlockState(), 3);
        var partialPlacement = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(RadioContent.WALL_ITEM),
                new BlockHitResult(Vec3.atCenterOf(support).add(0, 0, -0.5), Direction.NORTH, support, false));
        check(!RadioContent.WALL_ITEM.place(partialPlacement).consumesAction(), "Wall speaker attached to a non-sturdy face");
        level.setBlock(support, Blocks.AIR.defaultBlockState(), 3);

        var id = ResourceKey.create(Registries.RECIPE, Identifier.fromNamespaceAndPath("spatial_radio", "wall_speaker"));
        var recipe = server.getRecipeManager().byKey(id).orElseThrow().value();
        check(recipe instanceof ShapelessRecipe, "Wall speaker recipe must be shapeless");
        var input = CraftingInput.of(2, 1, java.util.List.of(new ItemStack(RadioContent.BOOKSHELF_ITEM), new ItemStack(Items.IRON_INGOT)));
        check(((ShapelessRecipe)recipe).matches(input, level), "Bookshelf speaker and bracket did not craft a wall speaker");
        check(((ShapelessRecipe)recipe).assemble(input).is(RadioContent.WALL_ITEM), "Wall speaker recipe produced the wrong item");
        var reversed = CraftingInput.of(2, 1, java.util.List.of(new ItemStack(Items.IRON_INGOT), new ItemStack(RadioContent.BOOKSHELF_ITEM)));
        check(((ShapelessRecipe)recipe).matches(reversed, level), "Wall speaker recipe depended on ingredient order");
    }

    private static RadioBlockEntity radio() { return new RadioBlockEntity(BlockPos.ZERO, RadioContent.RADIO.defaultBlockState()); }

    private static void rejects(Class<? extends RuntimeException> type, Runnable action) {
        try { action.run(); }
        catch (RuntimeException error) {
            if (type.isInstance(error)) return;
            throw error;
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
