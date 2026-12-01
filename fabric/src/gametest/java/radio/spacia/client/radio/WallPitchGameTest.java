package radio.spacia.client.radio;

import radio.spacia.GameTestNetwork;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import radio.spacia.protocol.RadioTiltConfigure;
import radio.spacia.radio.RadioBlockEntity;
import radio.spacia.radio.RadioContent;
import radio.spacia.radio.RadioGameplay;
import radio.spacia.radio.SpeakerChannel;
import radio.spacia.radio.WallSpeakerBlock;
import radio.spacia.station.StationCatalog;

public final class WallPitchGameTest implements FabricClientGameTest {
    private static final BlockPos POS = new BlockPos(2, 102, 0);
    private static final BlockPos UP = POS.above().north(2), DOWN = POS.above().south(2);

    @Override
    public void runTest(ClientGameTestContext context) {
        TestWorldSave saved;
        try (var world = context.worldBuilder().create()) {
            saved = world.getWorldSave();
            var server = world.getServer();
            server.runCommand("fill -3 100 -4 8 106 4 minecraft:air");
            server.runCommand("fill -3 100 -4 8 100 4 minecraft:stone");
            server.runCommand("gamemode creative @p");
            server.runCommand("tp @p 5.5 101 0.5 90 0");
            server.runOnServer(WallPitchGameTest::placementAndShapes);
            server.runCommand("setblock 1 102 0 minecraft:stone");
            server.runCommand("setblock 2 102 0 spatial_radio:wall_speaker[facing=east,rotation=4]");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitTicks(5);
            context.getInput().lookAt(POS);
            context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            context.waitForScreen(RadioScreen.class);
            check(context.computeOnClient(client -> ((RadioScreen)client.screen).data.tilt()) == 0, "Legacy wall state did not default to level");
            for (int tilt = 1; tilt <= 2; tilt++) {
                context.clickScreenButton("Up");
                int expected = tilt;
                context.waitFor(client -> client.screen instanceof RadioScreen radio && radio.data.tilt() == expected);
            }
            check(context.computeOnClient(client -> client.screen.children().stream()
                    .filter(widget -> widget instanceof Button button && button.getMessage().getString().equals("Up"))
                    .allMatch(widget -> !((Button)widget).active)), "Up control exceeded its aiming limit");
            context.takeScreenshot("wall-speaker-up-controls");
            for (int tilt = 1; tilt >= -2; tilt--) {
                context.clickScreenButton("Down");
                int expected = tilt;
                context.waitFor(client -> client.screen instanceof RadioScreen radio && radio.data.tilt() == expected);
            }
            check(context.computeOnClient(client -> client.screen.children().stream()
                    .filter(widget -> widget instanceof Button button && button.getMessage().getString().equals("Down"))
                    .allMatch(widget -> !((Button)widget).active)), "Down control exceeded its aiming limit");
            server.runOnServer(WallPitchGameTest::permissionsAndLocalSettings);
            context.clickScreenButton("Done");
            context.waitFor(client -> client.screen == null);
            server.runCommand("setblock 1 103 -2 minecraft:stone");
            server.runCommand("setblock 2 103 -2 spatial_radio:wall_speaker[facing=east,rotation=4,tilt=4]");
            server.runCommand("setblock 1 103 2 minecraft:stone");
            server.runCommand("setblock 2 103 2 spatial_radio:wall_speaker[facing=east,rotation=4,tilt=0]");
            server.runCommand("tp @p 6.5 101 3.5 135 0");
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitFor(client -> client.player.distanceToSqr(6.5, 101, 3.5) < 0.01
                    && client.level.getBlockState(UP).is(RadioContent.WALL) && client.level.getBlockState(DOWN).is(RadioContent.WALL));
            context.getInput().lookAt(POS.above());
            context.waitTicks(10);
            context.takeScreenshot("wall-speakers-up-and-down");
        }
        try (var reopened = saved.open()) {
            reopened.getServer().runOnServer(server -> {
                check(server.overworld().getBlockState(POS).getValue(WallSpeakerBlock.TILT) == 4, "Wall aiming was not saved");
                var radio = (RadioBlockEntity)server.overworld().getBlockEntity(POS);
                check(radio.channel() == SpeakerChannel.RIGHT && radio.volume() == 45 && !radio.enabled(), "Aiming changed saved playback settings");
            });
        }
        radio.spacia.GameTestCompletion.passed(getClass());
    }

    private static void placementAndShapes(MinecraftServer server) {
        var level = server.overworld();
        var player = server.getPlayerList().getPlayers().getFirst();
        var legacy = NbtUtils.writeBlockState(RadioContent.WALL.defaultBlockState());
        legacy.getCompound("Properties").orElseThrow().remove("tilt");
        legacy.getCompound("Properties").orElseThrow().remove("covered");
        check(WallSpeakerBlock.tilt(NbtUtils.readBlockState(server.registryAccess().lookupOrThrow(Registries.BLOCK), legacy)) == 0,
                "A saved wall speaker without tilt did not remain level");
        var pos = new BlockPos(0, 103, 0);
        float oldYaw = player.getYRot(), oldPitch = player.getXRot();
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            var support = pos.relative(facing.getOpposite());
            level.setBlock(support, Blocks.STONE.defaultBlockState(), 3);
            for (int yaw = 0; yaw < 16; yaw++) for (int tilt = -2; tilt <= 2; tilt++) {
                player.setYRot(yaw * 22.5f); player.setXRot(tilt * 22.5f);
                var placement = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(RadioContent.WALL_ITEM),
                        new BlockHitResult(Vec3.atCenterOf(support).add(facing.getStepX() * 0.5, 0, facing.getStepZ() * 0.5), facing, support, false));
                check(RadioContent.WALL_ITEM.place(placement).consumesAction(), "Pitched wall speaker could not be placed");
                var state = level.getBlockState(pos);
                check(WallSpeakerBlock.tilt(state) == tilt && state.getValue(BlockStateProperties.ROTATION_16) == yaw,
                        "Wall speaker did not aim toward the placing player's view");
                var shape = state.getShape(level, pos);
                for (var axis : Direction.Axis.values()) check(shape.min(axis) >= 0 && shape.max(axis) <= 1, "Tilted speaker shape exceeds its block");
                for (Rotation rotation : Rotation.values()) check(WallSpeakerBlock.tilt(state.rotate(rotation)) == tilt, "Rotating changed wall tilt");
                for (Mirror mirror : Mirror.values()) check(WallSpeakerBlock.tilt(state.mirror(mirror)) == tilt, "Mirroring changed wall tilt");
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
            level.setBlock(support, Blocks.AIR.defaultBlockState(), 3);
        }
        for (float pitch : new float[]{-90, 90}) {
            level.setBlock(pos.west(), Blocks.STONE.defaultBlockState(), 3);
            player.setXRot(pitch);
            var placement = new BlockPlaceContext(player, InteractionHand.MAIN_HAND, new ItemStack(RadioContent.WALL_ITEM),
                    new BlockHitResult(Vec3.atCenterOf(pos.west()).add(0.5, 0, 0), Direction.EAST, pos.west(), false));
            check(RadioContent.WALL_ITEM.place(placement).consumesAction(), "Extreme look angle prevented mounting");
            check(WallSpeakerBlock.tilt(level.getBlockState(pos)) == (pitch < 0 ? -2 : 2), "Placement did not clamp tilt");
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(pos.west(), Blocks.AIR.defaultBlockState(), 3);
        }
        player.setYRot(oldYaw); player.setXRot(oldPitch);
    }

    private static void permissionsAndLocalSettings(MinecraftServer server) {
        var level = server.overworld();
        var player = server.getPlayerList().getPlayers().getFirst();
        var radio = (RadioBlockEntity)level.getBlockEntity(POS);
        RadioGameplay.tilt(player, new RadioTiltConfigure(POS, UUID.randomUUID(), 2));
        check(WallSpeakerBlock.tilt(level.getBlockState(POS)) == -2, "Stale identity could adjust wall tilt");
        var foreign = POS.offset(0, 0, 2);
        var distant = POS.offset(20, 0, 0);
        for (var position : new BlockPos[]{foreign, distant}) {
            level.getChunkAt(position);
            level.setBlock(position.west(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(position, RadioContent.WALL.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), 3);
            var speaker = (RadioBlockEntity)level.getBlockEntity(position);
            speaker.claim(position.equals(foreign) ? UUID.randomUUID() : player.getUUID());
            RadioGameplay.tilt(player, new RadioTiltConfigure(position, speaker.id(), 2));
            check(WallSpeakerBlock.tilt(level.getBlockState(position)) == 0, "Ownership or distance gate allowed wall aiming");
        }
        var ordinary = POS.below().south(2);
        level.setBlock(ordinary, RadioContent.BOOKSHELF.defaultBlockState(), 3);
        var bookshelf = (RadioBlockEntity)level.getBlockEntity(ordinary);
        bookshelf.claim(player.getUUID());
        RadioGameplay.tilt(player, new RadioTiltConfigure(ordinary, bookshelf.id(), 2));
        check(!level.getBlockState(ordinary).hasProperty(WallSpeakerBlock.TILT), "Aiming added tilt to an ordinary speaker");
        var station = StationCatalog.get(server).create(player.getUUID(), "Wall aiming", "https://example.com/radio.mp3", false);
        radio.configure(player.getUUID(), station.id(), false, 45);
        radio.channel(player.getUUID(), SpeakerChannel.RIGHT);
        RadioGameplay.tilt(player, new RadioTiltConfigure(POS, radio.id(), 2));
        check(WallSpeakerBlock.tilt(level.getBlockState(POS)) == 2 && radio.station().equals(station.id())
                && radio.volume() == 45 && radio.channel() == SpeakerChannel.RIGHT && !radio.enabled(), "Aiming changed speaker playback settings");
        for (var position : new BlockPos[]{foreign, distant}) {
            level.setBlock(position, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(position.west(), Blocks.AIR.defaultBlockState(), 3);
        }
        level.setBlock(ordinary, Blocks.AIR.defaultBlockState(), 3);
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
