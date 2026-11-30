package radio.spacia.radio;

import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import radio.spacia.station.StationCatalog;

/** Runs with the loader's real content registration and world registries. */
public final class RadioBlockGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            world.getServer().runOnServer(server -> {
                ownership();
                persistence(server.registryAccess());
                volumeAndStationRemoval();
                defaults(server.registryAccess());
                orientation();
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
        }
        context.waitFor(client -> Thread.getAllStackTraces().keySet().stream()
                .noneMatch(thread -> thread.isAlive() && thread.getName().equals("Spatial Radio stations")), 200);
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
        var north = RadioContent.RADIO.defaultBlockState();
        check(north.rotate(Rotation.CLOCKWISE_90).getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.EAST, "Radio rotation failed");
        check(north.mirror(Mirror.LEFT_RIGHT).getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.SOUTH, "North radio mirror failed");
        var west = north.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST);
        check(west.mirror(Mirror.FRONT_BACK).getValue(BlockStateProperties.HORIZONTAL_FACING) == Direction.EAST, "West radio mirror failed");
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
