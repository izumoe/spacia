package radio.spacia.radio;

import radio.spacia.GameTestNetwork;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import radio.spacia.client.radio.RadioScreen;
import radio.spacia.protocol.RadioRedstoneConfigure;
import radio.spacia.protocol.RadioConfigure;
import radio.spacia.station.SpeakerGroups;
import radio.spacia.station.StationCatalog;

/** Exercises native redstone notifications, saved power intent and owner controls. */
public final class RadioRedstoneGameTest implements FabricClientGameTest {
    private static final BlockPos POS = new BlockPos(2, 101, 0);

    @Override public void runTest(ClientGameTestContext context) {
        TestWorldSave save;
        try (var world = context.worldBuilder().create()) {
            save = world.getWorldSave();
            world.getServer().runCommand("fill -4 100 -4 8 100 6 minecraft:stone");
            world.getServer().runCommand("gamemode creative @p");
            world.getServer().runCommand("tp @p 5.5 101 0.5 90 0");
            world.getServer().runOnServer(server -> {
                powerTransitions(server);
                linkedPower(server);
                persistence(server);
                permissions(server);
            });
            GameTestNetwork.waitForClientboundPackets(context, world.getServer());
            context.waitTicks(5);
            context.getInput().lookAt(POS);
            context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_RIGHT);
            context.waitForScreen(RadioScreen.class);
            check(context.computeOnClient(client -> client.screen.children().stream()
                    .anyMatch(widget -> widget instanceof Button button && button.getMessage().getString().equals("Off") && button.active)), "Manual power was disabled before redstone was enabled");
            context.clickScreenButton("Redstone: Off");
            context.waitFor(client -> client.screen instanceof RadioScreen && client.screen.children().stream()
                    .anyMatch(widget -> widget instanceof Button button && button.getMessage().getString().equals("Redstone: On")));
            check(context.computeOnClient(client -> client.screen.children().stream()
                    .anyMatch(widget -> widget instanceof Button button && button.getMessage().getString().equals("Off") && !button.active)), "Manual power stayed enabled under redstone control");
            context.takeScreenshot("radio-redstone-controls");
            context.clickScreenButton("Done");
            context.waitFor(client -> client.screen == null);
        }
        try (var reopened = save.open()) {
            reopened.getServer().runOnServer(server -> {
                var radio = (RadioBlockEntity)server.overworld().getBlockEntity(POS);
                check(radio.redstone() && !radio.enabled() && !radio.powered(), "Saved redstone mode or manual power intent changed");
            });
        }
        radio.spacia.GameTestCompletion.passed(getClass());
    }

    private static void powerTransitions(MinecraftServer server) {
        var level = server.overworld();
        UUID owner = server.getPlayerList().getPlayers().getFirst().getUUID(), station = UUID.randomUUID();
        RadioBlock[] blocks = {RadioContent.RADIO, RadioContent.MULTIROOM, RadioContent.BOOKSHELF,
                RadioContent.FLOORSTANDING, RadioContent.WALL, RadioContent.HIFI};
        for (var block : blocks) {
            var pos = POS.south(3);
            level.setBlock(pos.south(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(pos, block.defaultBlockState(), 3);
            var radio = (RadioBlockEntity)level.getBlockEntity(pos);
            check(!radio.redstone() && !radio.powered(), "New speaker unexpectedly uses redstone");
            radio.claim(owner); radio.configure(owner, station, true, 37); radio.channel(owner, SpeakerChannel.RIGHT);
            check(radio.powered() && level.getBlockState(pos).getValue(BlockStateProperties.LIT), "Manual power did not light the speaker");
            radio.redstone(owner, true);
            check(radio.enabled() && !radio.powered() && !level.getBlockState(pos).getValue(BlockStateProperties.LIT), "Unpowered redstone mode ignored the signal or lost manual intent");
            var leverPos = pos.east();
            level.setBlock(leverPos, Blocks.LEVER.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR), 3);
            ((LeverBlock)Blocks.LEVER).pull(level.getBlockState(leverPos), level, leverPos, null);
            check(radio.powered() && level.getBlockState(pos).getValue(BlockStateProperties.LIT), "Native lever did not power the speaker");
            radio.configure(owner, station, false, 37);
            check(!radio.enabled() && radio.powered(), "Manual group intent overrode active redstone power");
            ((LeverBlock)Blocks.LEVER).pull(level.getBlockState(leverPos), level, leverPos, null);
            check(!radio.powered() && !level.getBlockState(pos).getValue(BlockStateProperties.LIT), "Native lever did not stop the speaker");
            radio.redstone(owner, false);
            check(!radio.powered() && !radio.enabled(), "Disabling redstone changed saved manual power");
            radio.configure(owner, station, true, 37); radio.redstone(owner, true); radio.redstone(owner, false);
            check(radio.powered() && radio.enabled() && radio.volume() == 37 && radio.channel() == SpeakerChannel.RIGHT
                    && station.equals(radio.station()), "Changing modes lost playback settings");
            radio.clearStation();
            level.setBlock(leverPos, Blocks.REDSTONE_BLOCK.defaultBlockState(), 3); radio.redstone(owner, true);
            check(!radio.powered() && !level.getBlockState(pos).getValue(BlockStateProperties.LIT), "A signal powered a speaker with no station");
            level.setBlock(leverPos, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            level.setBlock(pos.south(), Blocks.AIR.defaultBlockState(), 3);
        }
    }

    private static void persistence(MinecraftServer server) {
        UUID owner = UUID.randomUUID(), station = UUID.randomUUID(), group = UUID.randomUUID();
        var radio = new RadioBlockEntity(BlockPos.ZERO, RadioContent.RADIO.defaultBlockState());
        radio.claim(owner); radio.configure(owner, station, true, 64); radio.link(owner, group); radio.redstone(owner, true);
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, server.registryAccess());
        radio.saveAdditional(output);
        var tag = output.buildResult();
        var loaded = new RadioBlockEntity(BlockPos.ZERO, RadioContent.RADIO.defaultBlockState());
        loaded.loadAdditional(TagValueInput.create(ProblemReporter.DISCARDING, server.registryAccess(), tag));
        check(loaded.redstone() && loaded.enabled() && loaded.volume() == 64 && group.equals(loaded.group()) && station.equals(loaded.station()), "Saving redstone mode changed manual or linked settings");
        tag.remove("redstone");
        loaded.loadAdditional(TagValueInput.create(ProblemReporter.DISCARDING, server.registryAccess(), tag));
        check(!loaded.redstone() && loaded.enabled() && loaded.powered(), "Legacy speaker lost manual power");
        rejects(() -> radio.redstone(UUID.randomUUID(), false));
        check(radio.redstone(), "Unauthorized edit changed redstone mode");
    }

    private static void linkedPower(MinecraftServer server) {
        var level = server.overworld(); var player = server.getPlayerList().getPlayers().getFirst();
        var station = StationCatalog.get(server).create(player.getUUID(), "Linked power", "https://example.com/radio.mp3", false);
        var group = SpeakerGroups.get(server).create(player.getUUID(), "Redstone rooms", station.id(), true);
        var leftPos = POS.south(3);
        var rightPos = leftPos.east(2);
        level.setBlock(leftPos, RadioContent.MULTIROOM.defaultBlockState(), 3);
        level.setBlock(rightPos, RadioContent.MULTIROOM.defaultBlockState(), 3);
        var left = (RadioBlockEntity)level.getBlockEntity(leftPos); var right = (RadioBlockEntity)level.getBlockEntity(rightPos);
        for (var radio : new RadioBlockEntity[]{left, right}) {
            radio.claim(player.getUUID()); radio.configure(player.getUUID(), station.id(), true, 41); radio.link(player.getUUID(), group.id());
        }
        left.redstone(player.getUUID(), true);
        check(!left.powered() && right.powered() && left.enabled() && right.enabled(), "Local redstone control changed shared power intent");
        level.setBlock(leftPos.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        RadioGameplay.configure(player, new RadioConfigure(rightPos, right.id(), station.id(), false, 67));
        check(left.powered() && !right.powered() && !left.enabled() && !right.enabled() && left.redstone() && !right.redstone(), "Shared manual power overrode local redstone control");
        check(left.volume() == 41 && right.volume() == 67, "Shared power changed another speaker's volume");
        for (var pos : new BlockPos[]{leftPos, rightPos, leftPos.west()}) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
    }

    private static void permissions(MinecraftServer server) {
        var level = server.overworld(); var player = server.getPlayerList().getPlayers().getFirst();
        level.setBlock(POS, RadioContent.BOOKSHELF.defaultBlockState(), 3);
        var radio = (RadioBlockEntity)level.getBlockEntity(POS); radio.claim(player.getUUID());
        var station = StationCatalog.get(server).create(player.getUUID(), "Redstone controls", "https://example.com/control.mp3", false);
        radio.configure(player.getUUID(), station.id(), false, 100);
        RadioGameplay.redstone(player, new RadioRedstoneConfigure(POS, UUID.randomUUID(), true));
        check(!radio.redstone(), "Stale identity changed redstone mode");
        for (var pos : new BlockPos[]{POS.north(2), POS.east(20)}) {
            level.getChunkAt(pos); level.setBlock(pos, RadioContent.BOOKSHELF.defaultBlockState(), 3);
            var other = (RadioBlockEntity)level.getBlockEntity(pos);
            other.claim(pos.equals(POS.north(2)) ? UUID.randomUUID() : player.getUUID());
            RadioGameplay.redstone(player, new RadioRedstoneConfigure(pos, other.id(), true));
            check(!other.redstone(), "Ownership or distance gate allowed redstone editing");
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        }
    }

    private static void rejects(Runnable operation) {
        try { operation.run(); throw new AssertionError("Unauthorized mode edit succeeded"); }
        catch (SecurityException expected) { }
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
