package radio.spacia.radio;

import radio.spacia.GameTestNetwork;
import java.util.Arrays;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Exercises the premium cabinet through real item placement, recipes and world registries. */
public final class HiFiSpeakerGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            world.getServer().runOnServer(server -> {
                var level = server.overworld();
                var player = server.getPlayerList().getPlayers().getFirst();
                var pos = new BlockPos(0, 101, 0);
                level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
                check(RadioContent.HIFI.kind() == RadioKind.HIFI && RadioKind.HIFI.directional(), "Hi-fi cabinet lost its directional speaker kind");
                float previousYaw = player.getYRot();
                for (int rotation = 0; rotation < 16; rotation++) {
                    player.setYRot(rotation * 22.5f);
                    var placement = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(RadioContent.HIFI_ITEM),
                            new BlockHitResult(Vec3.atCenterOf(pos.below()).add(0, 0.5, 0), Direction.UP, pos.below(), false));
                    check(RadioContent.HIFI_ITEM.place(placement).consumesAction(), "Hi-fi item could not be placed");
                    var state = level.getBlockState(pos);
                    check(state.is(RadioContent.HIFI) && state.getValue(BlockStateProperties.ROTATION_16) == rotation, "Hi-fi placement lost its angle");
                    check(level.getBlockEntity(pos) instanceof RadioBlockEntity radio && radio.canEdit(player.getUUID()), "Hi-fi placement lost its owner");
                    var shape = state.getShape(level, pos);
                    for (var axis : Direction.Axis.values()) check(shape.min(axis) >= 0 && shape.max(axis) <= 1, "Angled hi-fi cabinet exceeds its block");
                    check(shape.max(Direction.Axis.Y) >= 0.95, "Hi-fi cabinet lost its floorstanding height");
                    var drops = Block.getDrops(state, level, pos, level.getBlockEntity(pos));
                    check(drops.size() == 1 && drops.getFirst().is(RadioContent.HIFI_ITEM), "Hi-fi cabinet drops the wrong item");
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                }
                player.setYRot(previousYaw);
                var key = ResourceKey.create(Registries.RECIPE, Identifier.fromNamespaceAndPath("spatial_radio", "hifi_speaker"));
                var recipe = server.getRecipeManager().byKey(key).orElseThrow().value();
                check(recipe instanceof ShapedRecipe, "Hi-fi recipe is missing");
                var input = CraftingInput.of(3, 3, Arrays.asList(new ItemStack(Items.AIR), new ItemStack(Items.QUARTZ), new ItemStack(Items.AIR),
                        new ItemStack(Items.BLACK_DYE), new ItemStack(RadioContent.FLOORSTANDING_ITEM), new ItemStack(Items.BLACK_DYE),
                        new ItemStack(Items.IRON_INGOT), new ItemStack(Items.IRON_INGOT), new ItemStack(Items.IRON_INGOT)));
                check(((ShapedRecipe)recipe).matches(input, level), "Premium upgrade ingredients did not match");
                check(((ShapedRecipe)recipe).assemble(input).is(RadioContent.HIFI_ITEM), "Premium upgrade produced the wrong item");
                var incomplete = CraftingInput.of(1, 1, java.util.List.of(new ItemStack(RadioContent.FLOORSTANDING_ITEM)));
                check(!((ShapedRecipe)recipe).matches(incomplete, level), "Premium upgrade ignored its materials");
            });
            world.getServer().runCommand("fill -4 100 -4 6 103 4 minecraft:air");
            world.getServer().runCommand("fill -4 100 -4 6 100 4 minecraft:stone");
            world.getServer().runCommand("setblock -1 101 0 spatial_radio:hifi_speaker");
            world.getServer().runCommand("setblock 2 101 0 spatial_radio:hifi_speaker[rotation=1,lit=true]");
            int blue = 0x43728f;
            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                var radio = (RadioBlockEntity)server.overworld().getBlockEntity(new BlockPos(2, 101, 0));
                var grille = new ItemStack(RadioContent.GRILLE_ITEM);
                grille.set(DataComponents.DYED_COLOR, new DyedItemColor(blue));
                radio.claim(player.getUUID());
                radio.replaceGrille(player.getUUID(), grille);
            });
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("gamemode spectator @p");
            world.getServer().runCommand("tp @p 1.0 100.15 -2.5 0 6");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitFor(client -> client.player.position().distanceToSqr(new Vec3(1, 100.15, -2.5)) < 0.01
                    && client.level.getBlockEntity(new BlockPos(2, 101, 0)) instanceof RadioBlockEntity radio && radio.grilleColor() == blue
                    && client.level.getBlockState(new BlockPos(2, 101, 0)).getValue(RadioBlock.COVERED)
                    && client.level.getBlockState(new BlockPos(-1, 101, 0)).is(RadioContent.HIFI)
                    && !client.level.getBlockState(new BlockPos(-1, 101, 0)).getValue(RadioBlock.COVERED));
            world.getClientLevel().waitForChunksRender();
            for (int frame = 0; frame < 60; frame++) {
                context.waitTick();
                Path screenshot = context.takeScreenshot(TestScreenshotOptions.of("hifi-cabinets").disableCounterPrefix().withSize(854, 480));
                Vec3 centre = context.computeOnClient(client -> client.gameRenderer.projectPointToScreen(
                        new Vec3(2.5 + Math.sin(Math.PI / 8) * 4.72 / 16, 101.53, 0.5 - Math.cos(Math.PI / 8) * 4.72 / 16)));
                if (hasRenderedBlueGrille(screenshot, centre)) break;
                if (frame == 59) throw new AssertionError("Hi-fi gallery did not render its dyed full-front grille");
            }
        }
        radio.spacia.GameTestCompletion.passed(getClass());
    }

    private static boolean hasRenderedBlueGrille(Path screenshot, Vec3 centre) {
        try {
            var image = ImageIO.read(screenshot.toFile());
            int cx = (int)((centre.x + 1) * image.getWidth() / 2), cy = (int)((1 - centre.y) * image.getHeight() / 2);
            int blue = 0;
            for (int y = Math.max(0, cy - 10); y < Math.min(image.getHeight(), cy + 10); y++) {
                for (int x = Math.max(0, cx - 7); x < Math.min(image.getWidth(), cx + 7); x++) {
                    int rgb = image.getRGB(x, y), r = rgb >> 16 & 255, g = rgb >> 8 & 255, b = rgb & 255;
                    if (b > 45 && b < 190 && b > r * 1.8 && b > g * 1.15 && b < g * 1.4) blue++;
                }
            }
            return blue > 100;
        } catch (java.io.IOException error) { throw new AssertionError("Cannot inspect hi-fi gallery screenshot", error); }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
