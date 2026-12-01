package radio.spacia.radio;

import radio.spacia.GameTestNetwork;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.DyeRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Uses real recipes, item interactions, saved block entities and rendered chunk meshes. */
public final class SpeakerGrilleGameTest implements FabricClientGameTest {
    private static final int BLUE = 0x244fbc, RED = 0xd42c28;

    @Override public void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            world.getServer().runCommand("fill -6 100 -8 6 100 6 minecraft:stone");
            world.getServer().runCommand("fill -6 101 -5 6 106 6 minecraft:air");
            world.getServer().runCommand("tp @p 0.5 101 -5.5 0 12");
            world.getServer().runOnServer(server -> {
                recipes(server);
                persistence(server);
                interactions(server);
                drops(server);
            });
            world.getServer().runCommand("fill -6 101 1 6 106 1 minecraft:white_concrete");
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("gamemode creative @p");
            world.getServer().runOnServer(server -> {
                for (int x : new int[]{-2, 0, 2}) {
                    var pos = new BlockPos(x, 101, 0);
                    server.overworld().setBlock(pos, RadioContent.BOOKSHELF.defaultBlockState(), 3);
                    var radio = (RadioBlockEntity)server.overworld().getBlockEntity(pos);
                    radio.claim(player(server).getUUID());
                    radio.replaceGrille(player(server).getUUID(), grille(BLUE, "Blue"));
                }
                player(server).setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            });
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitFor(client -> client.level.getBlockEntity(new BlockPos(0, 101, 0)) instanceof RadioBlockEntity radio && radio.grilleColor() == BLUE);
            world.getClientLevel().waitForChunksRender();
            awaitRenderedGrilles(context, "grilles-blue", 0);
            world.getServer().runOnServer(server -> {
                for (int x : new int[]{-2, 0, 2}) {
                    var radio = (RadioBlockEntity)server.overworld().getBlockEntity(new BlockPos(x, 101, 0));
                    check(radio.getBlockState().getValue(RadioBlock.COVERED), "Recolour must keep the cover property unchanged");
                    radio.replaceGrille(player(server).getUUID(), grille(RED, "Red"));
                }
            });
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitFor(client -> ((RadioBlockEntity)client.level.getBlockEntity(new BlockPos(0, 101, 0))).grilleColor() == RED);
            world.getClientLevel().waitForChunksRender();
            awaitRenderedGrilles(context, "grilles-red", 1);
        }
        radio.spacia.GameTestCompletion.passed(getClass());
    }

    private static void recipes(MinecraftServer server) {
        var recipes = server.getRecipeManager();
        var craft = recipes.byKey(ResourceKey.create(Registries.RECIPE, id("speaker_grille"))).orElseThrow().value();
        var input = CraftingInput.of(3, 2, List.of(new ItemStack(Items.STRING), new ItemStack(Items.STRING), new ItemStack(Items.IRON_NUGGET),
                new ItemStack(Items.STRING), new ItemStack(Items.STRING), ItemStack.EMPTY));
        check(craft instanceof ShapelessRecipe shaped && shaped.matches(input, server.overworld()) && shaped.assemble(input).is(RadioContent.GRILLE_ITEM), "Missing grille recipe");
        var dye = (DyeRecipe)recipes.byKey(ResourceKey.create(Registries.RECIPE, id("speaker_grille_dyed"))).orElseThrow().value();
        for (DyeColor colourName : DyeColor.values()) {
            var blank = new ItemStack(RadioContent.GRILLE_ITEM);
            blank.set(DataComponents.CUSTOM_NAME, Component.literal("Living room"));
            var colour = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(colourName.getName() + "_dye")));
            var grid = CraftingInput.of(2, 1, List.of(blank, colour));
            check(dye.matches(grid, server.overworld()), "Vanilla dye does not match grille recipe");
            var result = dye.assemble(grid);
            check(result.is(RadioContent.GRILLE_ITEM) && result.getCount() == 1 && result.get(DataComponents.DYED_COLOR).rgb()
                    == (colour.get(DataComponents.DYE).getTextureDiffuseColor() & 0xffffff), "Dye did not produce its expected colour");
            check("Living room".equals(result.get(DataComponents.CUSTOM_NAME).getString()), "Dyeing lost custom components");
        }
        check(!dye.matches(CraftingInput.of(2, 1, List.of(new ItemStack(RadioContent.GRILLE_ITEM), new ItemStack(Items.STONE))), server.overworld()), "Non-dye matched colouring recipe");
        var mixed = CraftingInput.of(3, 1, List.of(grille(BLUE, "Mixed"), new ItemStack(Items.RED_DYE), new ItemStack(Items.WHITE_DYE)));
        check(dye.matches(mixed, server.overworld()) && dye.assemble(mixed).get(DataComponents.DYED_COLOR).rgb() != BLUE, "Existing colours cannot be mixed");
    }

    private static void persistence(MinecraftServer server) {
        var radio = new RadioBlockEntity(BlockPos.ZERO, RadioContent.RADIO.defaultBlockState());
        check(!radio.hasGrille() && radio.grilleColor() == 0x202020, "An undyed grille must use the dark default colour");
        UUID owner = UUID.randomUUID(), station = UUID.randomUUID(), group = UUID.randomUUID();
        radio.claim(owner); radio.configure(owner, station, true, 37); radio.link(owner, group); radio.channel(owner, SpeakerChannel.RIGHT);
        var supplied = grille(BLUE, "Bedroom"); supplied.setCount(5);
        check(radio.replaceGrille(owner, supplied).isEmpty(), "First grille unexpectedly replaced an item");
        supplied.set(DataComponents.DYED_COLOR, new DyedItemColor(RED));
        check(radio.grilleColor() == BLUE, "Stored grille aliases the held stack");
        rejects(SecurityException.class, () -> radio.replaceGrille(UUID.randomUUID(), ItemStack.EMPTY));
        rejects(IllegalArgumentException.class, () -> radio.replaceGrille(owner, new ItemStack(Items.DIRT)));
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, server.registryAccess());
        radio.saveAdditional(output);
        var loaded = new RadioBlockEntity(BlockPos.ZERO, RadioContent.RADIO.defaultBlockState());
        loaded.loadAdditional(TagValueInput.create(ProblemReporter.DISCARDING, server.registryAccess(), output.buildResult()));
        check(loaded.id().equals(radio.id()) && owner.equals(loaded.owner()) && station.equals(loaded.station()) && group.equals(loaded.group())
                && loaded.enabled() && loaded.volume() == 37 && loaded.channel() == SpeakerChannel.RIGHT, "Grille persistence changed playback settings");
        var removed = loaded.replaceGrille(owner, ItemStack.EMPTY);
        check(removed.getCount() == 1 && removed.get(DataComponents.DYED_COLOR).rgb() == BLUE
                && "Bedroom".equals(removed.get(DataComponents.CUSTOM_NAME).getString()) && !loaded.hasGrille(), "Saved grille lost colour or components");
        output.store("grille", ItemStack.OPTIONAL_CODEC, new ItemStack(Items.STONE));
        loaded.loadAdditional(TagValueInput.create(ProblemReporter.DISCARDING, server.registryAccess(), output.buildResult()));
        check(!loaded.hasGrille(), "Invalid saved grille was accepted");
    }

    private static void interactions(MinecraftServer server) {
        var level = server.overworld(); var player = player(server);
        player.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);
        RadioBlock[] blocks = {RadioContent.RADIO, RadioContent.MULTIROOM, RadioContent.BOOKSHELF, RadioContent.FLOORSTANDING, RadioContent.WALL, RadioContent.HIFI};
        for (int i = 0; i < blocks.length; i++) {
            var pos = new BlockPos(-5 + i * 2, 101, 4);
            level.setBlock(pos.south(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(pos, blocks[i].defaultBlockState(), 3);
            var radio = (RadioBlockEntity)level.getBlockEntity(pos);
            player.getInventory().clearContent();
            var blue = grille(BLUE, "Blue"); blue.setCount(2);
            player.setItemInHand(InteractionHand.MAIN_HAND, blue);
            check(use(player, pos).consumesAction() && radio.hasGrille() && radio.grilleColor() == BLUE && blue.getCount() == 1, "Grille did not attach through native item interaction");
            check(level.getBlockState(pos).getValue(RadioBlock.COVERED) && radio.canEdit(player.getUUID()), "Applying a grille lost block state or ownership");
            var red = grille(RED, "Red"); red.setCount(2); player.setItemInHand(InteractionHand.MAIN_HAND, red);
            check(use(player, pos).consumesAction() && red.getCount() == 1 && radio.grilleColor() == RED, "Replacing a grille did not consume one item");
            check(inventoryColour(player, BLUE) == 1, "Replacement did not return exactly one old grille");
            var single = grille(BLUE, "Single"); player.setItemInHand(InteractionHand.MAIN_HAND, single);
            check(use(player, pos).consumesAction() && single.isEmpty() && radio.grilleColor() == BLUE, "Single-item replacement did not consume and install its grille");
            var returned = player.getMainHandItem();
            check(returned.is(RadioContent.GRILLE_ITEM) && returned.getCount() == 1 && returned.get(DataComponents.DYED_COLOR).rgb() == RED
                    && "Red".equals(returned.get(DataComponents.CUSTOM_NAME).getString()), "Single-item replacement did not put the old grille in the authoritative held slot");
            player.getInventory().setItem(2, returned);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY); player.setShiftKeyDown(true);
            check(use(player, pos).consumesAction() && !radio.hasGrille() && !level.getBlockState(pos).getValue(RadioBlock.COVERED), "Sneaking with an empty hand did not remove the grille");
            player.setShiftKeyDown(false);
            check(inventoryColour(player, RED) == 1 && inventoryColour(player, BLUE) == 2
                    && "Single".equals(player.getMainHandItem().get(DataComponents.CUSTOM_NAME).getString()), "Removal did not preserve each returned grille");
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3); level.setBlock(pos.south(), Blocks.AIR.defaultBlockState(), 3);
        }
        var pos = new BlockPos(0, 101, 4); level.setBlock(pos, RadioContent.RADIO.defaultBlockState(), 3);
        var radio = (RadioBlockEntity)level.getBlockEntity(pos); var owner = UUID.randomUUID(); radio.claim(owner);
        var held = grille(BLUE, "Other"); player.setItemInHand(InteractionHand.MAIN_HAND, held);
        check(!use(player, pos).consumesAction() && held.getCount() == 1 && !radio.hasGrille(), "Another player could alter the grille");
        radio.replaceGrille(owner, grille(RED, "Private"));
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY); player.setShiftKeyDown(true);
        check(!use(player, pos).consumesAction() && radio.grilleColor() == RED && radio.hasGrille(), "Another player could remove the grille");
        player.setShiftKeyDown(false); radio.replaceGrille(owner, ItemStack.EMPTY);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(pos, RadioContent.RADIO.defaultBlockState(), 3);
        radio = (RadioBlockEntity)level.getBlockEntity(pos);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIRT));
        var offhand = grille(BLUE, "Offhand"); player.setItemInHand(InteractionHand.OFF_HAND, offhand);
        check(player.gameMode.useItemOn(player, level, offhand, InteractionHand.OFF_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false)).consumesAction()
                && offhand.isEmpty() && player.getOffhandItem().isEmpty() && radio.grilleColor() == BLUE && radio.canEdit(player.getUUID()), "Offhand grille placement did not claim and cover the radio");
        var offhandReplacement = grille(RED, "Offhand replacement");
        player.setItemInHand(InteractionHand.OFF_HAND, offhandReplacement);
        check(player.gameMode.useItemOn(player, level, offhandReplacement, InteractionHand.OFF_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false)).consumesAction()
                && offhandReplacement.isEmpty() && radio.grilleColor() == RED, "Offhand replacement did not install its grille");
        var offhandReturned = player.getOffhandItem();
        check(offhandReturned.is(RadioContent.GRILLE_ITEM) && offhandReturned.getCount() == 1
                && offhandReturned.get(DataComponents.DYED_COLOR).rgb() == BLUE
                && "Offhand".equals(offhandReturned.get(DataComponents.CUSTOM_NAME).getString())
                && player.getMainHandItem().is(Items.DIRT), "Offhand replacement did not return the old grille to the correct held slot");
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        radio.replaceGrille(player.getUUID(), ItemStack.EMPTY);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
    }

    private static void drops(MinecraftServer server) {
        var level = server.overworld(); var player = player(server); var pos = new BlockPos(0, 101, 4);
        level.setBlock(pos, RadioContent.BOOKSHELF.defaultBlockState(), 3);
        var radio = (RadioBlockEntity)level.getBlockEntity(pos); radio.claim(player.getUUID()); radio.replaceGrille(player.getUUID(), grille(BLUE, "Keep me"));
        level.setBlock(pos, level.getBlockState(pos).setValue(BlockStateProperties.LIT, true), 3);
        check(level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1)).isEmpty(), "Power/state update dropped a grille");
        for (int slot = 0; slot < 36; slot++) player.getInventory().setItem(slot, new ItemStack(Items.DIRT, 64));
        var replacement = grille(RED, "Red"); replacement.setCount(2); player.setItemInHand(InteractionHand.MAIN_HAND, replacement);
        check(use(player, pos).consumesAction(), "Full inventory prevented replacement");
        var returned = level.getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(2));
        check(returned.size() == 1 && returned.getFirst().getItem().get(DataComponents.DYED_COLOR).rgb() == BLUE, "Full inventory lost the returned grille");
        returned.forEach(ItemEntity::discard);
        player.gameMode.changeGameModeForPlayer(GameType.CREATIVE);
        var creative = grille(BLUE, "Creative"); creative.setCount(2); player.setItemInHand(InteractionHand.MAIN_HAND, creative);
        check(use(player, pos).consumesAction() && creative.getCount() == 2, "Creative placement consumed the grille");
        level.getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(2)).forEach(ItemEntity::discard);
        level.destroyBlock(pos, true);
        var broken = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1));
        check(broken.stream().filter(item -> item.getItem().is(RadioContent.GRILLE_ITEM)).mapToInt(item -> item.getItem().getCount()).sum() == 1, "Breaking a speaker lost or duplicated its grille");
        broken.forEach(ItemEntity::discard);
        level.setBlock(pos.south(), Blocks.STONE.defaultBlockState(), 3); level.setBlock(pos, RadioContent.WALL.defaultBlockState(), 3);
        radio = (RadioBlockEntity)level.getBlockEntity(pos); radio.claim(player.getUUID()); radio.replaceGrille(player.getUUID(), grille(RED, "Wall"));
        level.setBlock(pos.south(), Blocks.AIR.defaultBlockState(), 3);
        var unsupported = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1));
        check(level.getBlockState(pos).isAir() && unsupported.stream().filter(item -> item.getItem().is(RadioContent.GRILLE_ITEM)).mapToInt(item -> item.getItem().getCount()).sum() == 1,
                "Removing wall support lost or duplicated its grille");
        unsupported.forEach(ItemEntity::discard); player.getInventory().clearContent();
    }

    private static net.minecraft.world.InteractionResult use(ServerPlayer player, BlockPos pos) {
        return player.gameMode.useItemOn(player, player.level(), player.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false));
    }
    private static ServerPlayer player(MinecraftServer server) { return server.getPlayerList().getPlayers().getFirst(); }
    private static Identifier id(String path) { return Identifier.fromNamespaceAndPath("spatial_radio", path); }
    private static ItemStack grille(int colour, String name) {
        var stack = new ItemStack(RadioContent.GRILLE_ITEM); stack.set(DataComponents.DYED_COLOR, new DyedItemColor(colour));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name)); return stack;
    }
    private static int inventoryColour(ServerPlayer player, int colour) {
        int count = 0;
        for (int slot = 0; slot < 36; slot++) {
            var stack = player.getInventory().getItem(slot);
            if (stack.is(RadioContent.GRILLE_ITEM) && stack.get(DataComponents.DYED_COLOR).rgb() == colour) count += stack.getCount();
        }
        return count;
    }
    private static void awaitRenderedGrilles(ClientGameTestContext context, String name, int colour) {
        int[] counts = null;
        for (int frame = 0; frame < 60; frame++) {
            context.waitTick();
            var screenshot = context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix().withSize(854, 480));
            int[][] panels = context.computeOnClient(client -> {
                var bounds = new int[3][4];
                for (int i = 0; i < bounds.length; i++) {
                    var lower = client.gameRenderer.projectPointToScreen(new Vec3(i * 2 - 2 + 0.3, 101.125, 2.75 / 16));
                    var upper = client.gameRenderer.projectPointToScreen(new Vec3(i * 2 - 2 + 0.7, 101.625, 2.75 / 16));
                    bounds[i] = new int[]{(int)((Math.min(lower.x, upper.x) + 1) * 427), (int)((1 - Math.max(lower.y, upper.y)) * 240),
                            (int)((Math.max(lower.x, upper.x) + 1) * 427), (int)((1 - Math.min(lower.y, upper.y)) * 240)};
                }
                return bounds;
            });
            counts = colours(screenshot, panels);
            boolean rendered = true;
            for (int i = 0; i < panels.length; i++) {
                int area = (panels[i][2] - panels[i][0]) * (panels[i][3] - panels[i][1]);
                rendered &= area > 100 && counts[i * 2 + colour] > area * 0.8 && counts[i * 2 + 1 - colour] < 10;
            }
            if (rendered) return;
        }
        throw new AssertionError("Grille meshes did not render " + name + ": " + java.util.Arrays.toString(counts));
    }
    private static int[] colours(Path screenshot, int[][] panels) {
        try {
            var image = ImageIO.read(screenshot.toFile()); var counts = new int[6];
            // Sample only the cloth inside each front panel; sky, cabinet sides and the hotbar cannot satisfy this check.
            for (int panel = 0; panel < panels.length; panel++) {
                var bounds = panels[panel];
                check(bounds[0] >= 0 && bounds[1] >= 0 && bounds[2] <= image.getWidth() && bounds[3] <= image.getHeight(), "Grille is outside the captured frame");
                for (int y = bounds[1]; y < bounds[3]; y++) for (int x = bounds[0]; x < bounds[2]; x++) {
                    int rgb = image.getRGB(x, y), r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
                    if (b > 40 && b > r * 2 && b > g * 1.6) counts[panel * 2]++;
                    if (r > 40 && r > g * 2 && r > b * 2) counts[panel * 2 + 1]++;
                }
            }
            return counts;
        } catch (java.io.IOException error) { throw new AssertionError("Cannot read grille screenshot", error); }
    }
    private static void rejects(Class<? extends RuntimeException> type, Runnable action) {
        try { action.run(); } catch (RuntimeException error) { if (type.isInstance(error)) return; throw error; }
        throw new AssertionError("Expected " + type.getSimpleName());
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
