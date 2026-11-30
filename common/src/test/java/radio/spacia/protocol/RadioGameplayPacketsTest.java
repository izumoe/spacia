package radio.spacia.protocol;

import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.junit.jupiter.api.Test;
import radio.spacia.radio.SpeakerChannel;
import static org.junit.jupiter.api.Assertions.*;

class RadioGameplayPacketsTest {
    private static final BlockPos POS = new BlockPos(-23, 80, 45);
    private static final UUID RADIO = UUID.randomUUID(), STATION = UUID.randomUUID();

    @Test
    void roundTripsRadioControlsAndStationEditsIncludingNoSelection() {
        roundTrip(RadioConfigure.CODEC, new RadioConfigure(POS, RADIO, STATION, true, 73));
        roundTrip(RadioConfigure.CODEC, new RadioConfigure(POS, RADIO, null, false, 0));
        roundTrip(StationSave.CODEC, new StationSave(POS, RADIO, null, "Night", "https://example.com/radio", false));
        roundTrip(StationSave.CODEC, new StationSave(POS, RADIO, STATION, "Day", "https://example.com/radio", true));
        roundTrip(StationDelete.CODEC, new StationDelete(POS, RADIO, STATION));
        roundTrip(RadioVoiceStop.CODEC, new RadioVoiceStop(RADIO));
        roundTrip(RadioGain.CODEC, new RadioGain(RADIO, 100));
        roundTrip(RadioError.CODEC, new RadioError(RADIO, "invalid_station"));
        roundTrip(RadioLink.CODEC, new RadioLink(POS, RADIO, STATION));
        roundTrip(RadioLink.CODEC, new RadioLink(POS, RADIO, null));
        roundTrip(GroupSave.CODEC, new GroupSave(POS, RADIO, null, "Downstairs"));
        roundTrip(GroupSave.CODEC, new GroupSave(POS, RADIO, STATION, "Upstairs"));
        roundTrip(GroupDelete.CODEC, new GroupDelete(POS, RADIO, STATION));
        roundTrip(StationSilence.CODEC, new StationSilence(STATION));
        roundTrip(StationRetry.CODEC, new StationRetry(STATION));
        for (var channel : SpeakerChannel.values()) {
            roundTrip(RadioChannelConfigure.CODEC, new RadioChannelConfigure(POS, RADIO, channel));
            roundTrip(RadioVoice.CODEC, new RadioVoice(RADIO, STATION, 1, 2, 3, 70, 3, channel, 0));
        }
        roundTrip(RadioVoice.CODEC, new RadioVoice(RADIO, STATION, 1, 2, 3, 70, -1, SpeakerChannel.MONO, 0));
    }

    @Test
    void wallTiltIsBoundedAndRoundTripsInControlsPanelsAndVoices() {
        for (int tilt = -2; tilt <= 2; tilt++) {
            roundTrip(RadioTiltConfigure.CODEC, new RadioTiltConfigure(POS, RADIO, tilt));
            roundTrip(RadioVoice.CODEC, new RadioVoice(RADIO, STATION, 1, 2, 3, 70, 3, SpeakerChannel.RIGHT, tilt));
            roundTrip(RadioPanel.CODEC, new RadioPanel(POS, RADIO, null, false, 100, true, false, List.of(), null, List.of(), SpeakerChannel.MONO, tilt, false));
        }
        for (int invalid : new int[]{-3, 3, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> new RadioTiltConfigure(POS, RADIO, invalid));
            assertThrows(IllegalArgumentException.class, () -> new RadioVoice(RADIO, STATION, 0, 0, 0, 100, 0, SpeakerChannel.MONO, invalid));
            assertThrows(IllegalArgumentException.class, () -> new RadioPanel(POS, RADIO, null, false, 100, true, false, List.of(), null, List.of(), SpeakerChannel.MONO, invalid, false));
        }
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeBlockPos(POS).writeUUID(RADIO).writeByte(-3);
            assertThrows(IllegalArgumentException.class, () -> RadioTiltConfigure.CODEC.decode(buffer));
            buffer.clear();
            RadioVoice.CODEC.encode(buffer, new RadioVoice(RADIO, STATION, 0, 0, 0, 100, 0, SpeakerChannel.MONO, 0));
            buffer.setByte(buffer.writerIndex() - 1, 3);
            assertThrows(IllegalArgumentException.class, () -> RadioVoice.CODEC.decode(buffer));
            buffer.clear();
            RadioPanel.CODEC.encode(buffer, new RadioPanel(POS, RADIO, null, false, 100, true, false, List.of(), null, List.of(), SpeakerChannel.MONO, 0, false));
            buffer.setByte(buffer.writerIndex() - 2, 253);
            assertThrows(IllegalArgumentException.class, () -> RadioPanel.CODEC.decode(buffer));
        } finally { buffer.release(); }
    }

    @Test
    void roundTripsPickerWithOnlyTheOwnersUrls() {
        var mine = new RadioPanel.StationInfo(STATION, "Mine", "https://example.com/private", false, true);
        var shared = new RadioPanel.StationInfo(UUID.randomUUID(), "Shared", "", true, false);
        roundTrip(RadioPanel.CODEC, new RadioPanel(POS, RADIO, STATION, true, 80, true, true, List.of(mine, shared), STATION,
                List.of(new RadioPanel.GroupInfo(STATION, "Downstairs")), SpeakerChannel.LEFT, 0, true));
        roundTrip(RadioPanel.CODEC, new RadioPanel(POS, RADIO, null, false, 100, false, false, List.of(), null, List.of(), SpeakerChannel.MONO, 0, false));
        assertThrows(IllegalArgumentException.class, () -> new RadioPanel.StationInfo(STATION, "Hidden", "", false, false));
        assertThrows(IllegalArgumentException.class, () -> new RadioPanel.StationInfo(STATION, "Shared", "https://example.com/secret", true, false));
    }

    @Test
    void boundsPacketListsTextAndVolume() {
        assertThrows(IllegalArgumentException.class, () -> new RadioConfigure(POS, RADIO, null, false, -1));
        assertThrows(IllegalArgumentException.class, () -> new RadioGain(RADIO, 101));
        assertThrows(IllegalArgumentException.class, () -> new StationSave(POS, RADIO, null, "a".repeat(49), "", false));
        assertThrows(IllegalArgumentException.class, () -> new StationSave(POS, RADIO, null, "Name", "a".repeat(4097), false));
        var row = new RadioPanel.StationInfo(STATION, "Shared", "", true, false);
        assertThrows(IllegalArgumentException.class, () -> new RadioPanel(POS, RADIO, null, false, 100, true, false,
                java.util.Collections.nCopies(257, row), null, List.of(), SpeakerChannel.MONO, 0, false));
        assertThrows(IllegalArgumentException.class, () -> new RadioVoice(RADIO, STATION, Double.NaN, 0, 0, 100, -1, SpeakerChannel.MONO, 0));
        assertThrows(IllegalArgumentException.class, () -> new RadioVoice(RADIO, STATION, 0, 0, 0, 100, 16, SpeakerChannel.MONO, 0));
        assertThrows(NullPointerException.class, () -> new RadioChannelConfigure(POS, RADIO, null));
        assertThrows(NullPointerException.class, () -> new RadioVoice(RADIO, STATION, 0, 0, 0, 100, -1, null, 0));
        assertThrows(NullPointerException.class, () -> new RadioPanel(POS, RADIO, null, false, 100, true, false,
                List.of(), null, List.of(), null, 0, false));
    }

    @Test
    void rejectsUnknownChannelIdsBeforeApplyingControlsOrVoices() {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeBlockPos(POS).writeUUID(RADIO).writeByte(3);
            assertThrows(IllegalArgumentException.class, () -> RadioChannelConfigure.CODEC.decode(buffer));
            buffer.clear();
            RadioVoice.CODEC.encode(buffer, new RadioVoice(RADIO, STATION, 0, 0, 0, 100, -1, SpeakerChannel.MONO, 0));
            buffer.setByte(buffer.writerIndex() - 2, 255);
            assertThrows(IllegalArgumentException.class, () -> RadioVoice.CODEC.decode(buffer));
            buffer.clear();
            RadioPanel.CODEC.encode(buffer, new RadioPanel(POS, RADIO, null, false, 100, true, false,
                    List.of(), null, List.of(), SpeakerChannel.MONO, 0, false));
            buffer.setByte(buffer.writerIndex() - 2, 3);
            assertThrows(IllegalArgumentException.class, () -> RadioPanel.CODEC.decode(buffer));
        } finally { buffer.release(); }
    }

    @Test
    void roundTripsVoiceCredentials() {
        var bootstrap = new RadioBootstrap("localhost", 25566, new byte[32], new byte[32], STATION, 1.5, 2.5, 3.5);
        var packet = new StationPlayback(bootstrap);
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            StationPlayback.CODEC.encode(buffer, packet);
            var copy = StationPlayback.CODEC.decode(buffer);
            assertEquals(STATION, copy.bootstrap().station());
            assertArrayEquals(bootstrap.token(), copy.bootstrap().token());
            assertEquals(0, buffer.readableBytes());
        } finally { buffer.release(); }
    }

    private static <T> void roundTrip(StreamCodec<FriendlyByteBuf, T> codec, T value) {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            codec.encode(buffer, value);
            assertEquals(value, codec.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally { buffer.release(); }
    }
}
