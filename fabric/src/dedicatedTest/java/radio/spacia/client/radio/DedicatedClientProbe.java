package radio.spacia.client.radio;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import radio.spacia.client.audio.PcmSound;
import radio.spacia.client.audio.SpatialAudio;
import radio.spacia.protocol.GroupSave;
import radio.spacia.protocol.RadioConfigure;
import radio.spacia.protocol.RadioChannelConfigure;
import radio.spacia.protocol.RadioTiltConfigure;
import radio.spacia.protocol.RadioVoice;
import radio.spacia.protocol.RadioLink;
import radio.spacia.protocol.StationSave;
import radio.spacia.radio.SpeakerChannel;
import radio.spacia.radio.RadioBlockEntity;
import radio.spacia.radio.RadioContent;
import net.minecraft.core.component.DataComponents;
import radio.spacia.integration.client.RadioStreamClient;
import radio.spacia.transport.MoqAudioClient;

/** Test-only controller; all radio mutations travel through the real client connection. */
public final class DedicatedClientProbe implements ClientModInitializer {
    private static final List<BlockPos> ARENA_SPEAKERS = List.of(new BlockPos(2, 101, 0), new BlockPos(2, 101, 2), new BlockPos(2, 101, 4));
    private static final AtomicLong PCM_READS = new AtomicLong();
    private static final AtomicLong NONSILENT_READS = new AtomicLong();
    private static final AtomicLong MEDIA_CONNECTIONS = new AtomicLong();
    private static volatile MoqAudioClient media;
    private static volatile int mediaPort;
    private final ArrayList<PcmSound> sounds = new ArrayList<>();
    private final Path directory = Path.of(System.getProperty("spatialradio.test.directory"));
    private final String address = System.getProperty("spatialradio.test.server");
    private int ticks;
    private int acknowledged;
    private int currentId;
    private JsonObject command;
    private Object previousScreen;
    private boolean connecting;
    private boolean listening;
    private long soundStarts;
    private long radioScreenInits, radioScreenRemovals, radioEscapeKeys;
    private String lastRadioScreen = "", lastOpenTarget = "", lastOpenBlock = "", lastOpenResult = "";
    private String error;

    @Override public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof RadioScreen radio)) return;
            radioScreenInits++;
            lastRadioScreen = radio.data.radio() + " at " + radio.data.pos().toShortString() + " open=" + radio.data.open();
            ScreenEvents.remove(screen).register(removed -> radioScreenRemovals++);
            ScreenKeyboardEvents.beforeKeyPress(screen).register((current, event) -> {
                if (event.isEscape()) radioEscapeKeys++;
            });
        });
    }

    public static void recordPcm(ByteBuffer pcm) {
        if (pcm == null || !pcm.hasRemaining()) return;
        PCM_READS.incrementAndGet();
        var data = pcm.duplicate().order(ByteOrder.nativeOrder());
        while (data.remaining() >= 2) if (Math.abs((int)data.getShort()) > 32) {
            NONSILENT_READS.incrementAndGet();
            break;
        }
    }

    public static void recordConnection(MoqAudioClient connection, int port) {
        media = connection;
        mediaPort = port;
        MEDIA_CONNECTIONS.incrementAndGet();
    }

    private void tick(Minecraft client) {
        if (++ticks % 5 != 0) return;
        try {
            if (!listening) {
                client.getSoundManager().addListener((sound, event, range) -> {
                    if (sound instanceof PcmSound pcm) { sounds.add(pcm); soundStarts++; }
                });
                listening = true;
            }
            if (!connecting && client.gui.screen() instanceof TitleScreen) connect(client);
            Path input = directory.resolve("command.json");
            if (Files.exists(input)) {
                var next = JsonParser.parseString(Files.readString(input)).getAsJsonObject();
                if (next.get("id").getAsInt() > currentId) {
                    command = next; currentId = next.get("id").getAsInt();
                    previousScreen = client.gui.screen();
                    execute(client);
                }
            }
            if (command != null && complete(client)) { acknowledged = currentId; command = null; }
            if (client.gui.screen() instanceof DisconnectedScreen disconnected) error = disconnected.getNarrationMessage().getString();
        } catch (Exception failure) {
            error = failure.toString();
        }
        try { writeStatus(client); }
        catch (Exception failure) { throw new IllegalStateException("Cannot write dedicated test status", failure); }
    }

    private void connect(Minecraft client) {
        connecting = true;
        client.options.pauseOnLostFocus = false;
        client.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.2);
        client.options.getSoundSourceOptionInstance(SoundSource.BLOCKS).set(1.0);
        ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(address),
                new ServerData("Dedicated test", address, ServerData.Type.OTHER), false, null);
    }

    private void execute(Minecraft client) throws java.io.IOException {
        String action = command.get("action").getAsString();
        switch (action) {
            case "open" -> {
                var coordinates = command.getAsJsonArray("pos");
                var pos = new BlockPos(coordinates.get(0).getAsInt(), coordinates.get(1).getAsInt(), coordinates.get(2).getAsInt());
                lastOpenTarget = pos.toShortString();
                lastOpenBlock = BuiltInRegistries.BLOCK.getKey(client.level.getBlockState(pos).getBlock()).toString();
                lastOpenResult = client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false)).toString();
            }
            case "station" -> {
                var panel = ((RadioScreen)client.gui.screen()).data;
                UUID station = command.has("station") ? UUID.fromString(command.get("station").getAsString()) : null;
                ClientPlayNetworking.send(new StationSave(panel.pos(), panel.radio(), station,
                        command.get("name").getAsString(), command.get("url").getAsString(), command.get("public").getAsBoolean()));
            }
            case "configure" -> {
                var panel = ((RadioScreen)client.gui.screen()).data;
                ClientPlayNetworking.send(new RadioConfigure(panel.pos(), panel.radio(), UUID.fromString(command.get("station").getAsString()),
                        command.get("enabled").getAsBoolean(), command.get("volume").getAsInt()));
            }
            case "channel" -> {
                var panel = ((RadioScreen)client.gui.screen()).data;
                ClientPlayNetworking.send(new RadioChannelConfigure(panel.pos(), panel.radio(),
                        SpeakerChannel.valueOf(command.get("channel").getAsString())));
            }
            case "tilt" -> {
                var panel = ((RadioScreen)client.gui.screen()).data;
                ClientPlayNetworking.send(new RadioTiltConfigure(panel.pos(), panel.radio(), command.get("tilt").getAsInt()));
            }
            case "redstone" -> {
                var panel = ((RadioScreen)client.gui.screen()).data;
                ClientPlayNetworking.send(new radio.spacia.protocol.RadioRedstoneConfigure(panel.pos(), panel.radio(), command.get("enabled").getAsBoolean()));
            }
            case "personalVolume" -> {
                radio.spacia.client.audio.ClientRadioSettings.setVolume(command.get("volume").getAsInt());
                radio.spacia.client.audio.ClientRadioSettings.save();
            }
            case "use" -> {
                var coordinates = command.getAsJsonArray("pos");
                var pos = new BlockPos(coordinates.get(0).getAsInt(), coordinates.get(1).getAsInt(), coordinates.get(2).getAsInt());
                client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
            }
            case "group" -> {
                var panel = ((RadioScreen)client.gui.screen()).data;
                ClientPlayNetworking.send(new GroupSave(panel.pos(), panel.radio(), null, command.get("name").getAsString()));
            }
            case "link" -> {
                var panel = ((RadioScreen)client.gui.screen()).data;
                ClientPlayNetworking.send(new RadioLink(panel.pos(), panel.radio(), UUID.fromString(command.get("group").getAsString())));
            }
            case "close" -> client.gui.setScreen(null);
            case "dropMedia" -> media.close();
            case "disconnect" -> client.disconnect(new TitleScreen(), false);
            case "reconnect" -> connect(client);
            case "stop" -> client.stop();
            default -> throw new IllegalArgumentException("Unknown dedicated test action: " + action);
        }
    }

    private boolean complete(Minecraft client) {
        return switch (command.get("action").getAsString()) {
            case "open", "station", "configure", "channel", "tilt", "redstone", "group", "link" -> client.gui.screen() instanceof RadioScreen && client.gui.screen() != previousScreen;
            case "disconnect" -> client.level == null;
            case "reconnect" -> client.level != null && client.player != null;
            default -> true;
        };
    }

    private void writeStatus(Minecraft client) throws Exception {
        sounds.removeIf(PcmSound::isStopped);
        var status = new JsonObject();
        status.addProperty("ack", acknowledged);
        status.addProperty("connected", client.level != null && client.player != null);
        status.addProperty("arenaLoaded", client.level != null && client.level.isLoaded(new BlockPos(-4, 100, -4))
                && client.level.isLoaded(new BlockPos(10, 108, 10)));
        status.addProperty("integratedServer", client.getSingleplayerServer() != null);
        status.addProperty("activeVoices", sounds.stream().filter(client.getSoundManager()::isActive).count());
        status.addProperty("soundStarts", soundStarts);
        status.addProperty("radioScreenInits", radioScreenInits);
        status.addProperty("radioScreenRemovals", radioScreenRemovals);
        status.addProperty("radioEscapeKeys", radioEscapeKeys);
        status.addProperty("lastRadioScreen", lastRadioScreen);
        status.addProperty("lastOpenTarget", lastOpenTarget);
        status.addProperty("lastOpenBlock", lastOpenBlock);
        status.addProperty("lastOpenResult", lastOpenResult);
        var channels = new JsonObject();
        var tilts = new JsonObject();
        var playback = new JsonObject();
        var voicesField = RadioStreamClient.class.getDeclaredField("VOICES");
        voicesField.setAccessible(true);
        for (var entry : ((Map<?, ?>)voicesField.get(null)).entrySet()) {
            var definitionField = entry.getValue().getClass().getDeclaredField("definition");
            definitionField.setAccessible(true);
            var definition = (RadioVoice)definitionField.get(entry.getValue());
            channels.addProperty(entry.getKey().toString(), definition.channel().name());
            tilts.addProperty(entry.getKey().toString(), definition.tilt());
            playback.addProperty(entry.getKey().toString(), RadioStreamClient.status(definition.radio(), definition.station(), true).name());
        }
        status.add("voiceChannels", channels);
        status.add("voiceTilts", tilts);
        status.add("playbackStatuses", playback);
        status.addProperty("radioRange", radio.spacia.client.audio.ClientRadioSettings.range());
        status.addProperty("personalVolume", radio.spacia.client.audio.ClientRadioSettings.volume());
        status.addProperty("maxRadioGain", sounds.stream().filter(client.getSoundManager()::isActive).mapToDouble(PcmSound::getVolume).max().orElse(0));
        var grilles = new JsonObject();
        if (client.level != null) for (var pos : ARENA_SPEAKERS) {
            if (client.level.getBlockEntity(pos) instanceof RadioBlockEntity radio && radio.hasGrille()) {
                grilles.addProperty(radio.id().toString(), radio.grilleColor());
            }
        }
        status.add("grilleColors", grilles);
        if (client.player != null) {
            var held = client.player.getMainHandItem();
            var position = new JsonArray();
            position.add(client.player.getX()); position.add(client.player.getY()); position.add(client.player.getZ());
            status.add("playerPosition", position);
            status.addProperty("playerYaw", client.player.getYRot());
            status.addProperty("playerPitch", client.player.getXRot());
            status.addProperty("playerSneaking", client.player.isShiftKeyDown());
            status.addProperty("heldItem", BuiltInRegistries.ITEM.getKey(held.getItem()).toString());
            var colour = held.get(DataComponents.DYED_COLOR);
            status.addProperty("heldGrilleColor", held.is(RadioContent.GRILLE_ITEM) && colour != null ? colour.rgb() & 0xffffff : -1);
        }
        status.addProperty("pcmReads", PCM_READS.get());
        status.addProperty("nonsilentReads", NONSILENT_READS.get());
        status.addProperty("mediaConnections", MEDIA_CONNECTIONS.get());
        status.addProperty("mediaPort", mediaPort);
        status.addProperty("musicGain", SpatialAudio.musicGain());
        status.addProperty("screen", client.gui.screen() == null ? "" : client.gui.screen().getClass().getSimpleName());
        if (error != null) status.addProperty("error", error);
        if (client.gui.screen() instanceof RadioScreen radio) {
            var panel = radio.data;
            var detail = new JsonObject();
            detail.addProperty("radio", panel.radio().toString());
            detail.addProperty("station", panel.station() == null ? "" : panel.station().toString());
            detail.addProperty("group", panel.group() == null ? "" : panel.group().toString());
            detail.addProperty("enabled", panel.enabled());
            detail.addProperty("editable", panel.editable());
            detail.addProperty("volume", panel.volume());
            detail.addProperty("channel", panel.channel().name());
            detail.addProperty("tilt", panel.tilt());
            detail.addProperty("redstone", panel.redstone());
            var rows = new JsonArray();
            for (var station : panel.stations()) {
                var row = new JsonObject();
                row.addProperty("id", station.id().toString()); row.addProperty("name", station.name());
                row.addProperty("mine", station.mine()); row.addProperty("public", station.isPublic());
                row.addProperty("urlEmpty", station.url().isEmpty()); rows.add(row);
            }
            detail.add("stations", rows); status.add("panel", detail);
        }
        Path temporary = directory.resolve("status.tmp");
        Files.writeString(temporary, status.toString());
        Files.move(temporary, directory.resolve("status.json"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
