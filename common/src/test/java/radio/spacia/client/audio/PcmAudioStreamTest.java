package radio.spacia.client.audio;

import radio.spacia.radio.SpeakerChannel;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PcmAudioStreamTest {
    @Test
    void timelineReadersKeepIndependentWoolFiltersAndLifetimes() throws Exception {
        try (var timeline = new PcmTimeline(48000)) {
            short[] samples = new short[24000]; java.util.Arrays.fill(samples, (short)10000);
            timeline.offer(samples, 0, 1); assertTrue(timeline.start(24000));
            try (var muffled = new PcmAudioStream(timeline.openReader(SpeakerChannel.MONO)); var clear = new PcmAudioStream(timeline.openReader(SpeakerChannel.MONO))) {
                muffled.setOcclusion(Occlusion.fromPaths(0, 5, 5, false));
                var silence = muffled.read(9600);
                while (silence.hasRemaining()) assertEquals(0, silence.getShort());
                var audible = clear.read(9600);
                while (audible.hasRemaining()) assertEquals(10000, audible.getShort());
                muffled.close();
                assertFalse(clear.isClosed()); assertFalse(timeline.isClosed());
                assertEquals(10000, clear.read(9600).getShort());
                timeline.close(); assertTrue(clear.isClosed());
            }
        }
    }

    @Test
    void suppliesMono48kPcmWithoutWaitingForAProducer() throws Exception {
        PcmBuffer buffer = new PcmBuffer(4);
        buffer.offer(new short[]{17, -8});
        PcmAudioStream stream = new PcmAudioStream(buffer);
        ByteBuffer output = stream.read(8).order(ByteOrder.nativeOrder());
        assertTrue(output.isDirect());
        assertEquals(17, output.getShort());
        assertEquals(-8, output.getShort());
        assertEquals(0, output.getShort());
        assertEquals(0, output.getShort());
        assertEquals(48000, stream.getFormat().getSampleRate());
        assertEquals(1, stream.getFormat().getChannels());
        stream.close();
        assertThrows(IllegalStateException.class, () -> buffer.offer(new short[]{1}));
    }

    @Test
    void woolOcclusionSilencesTheActualStreamAdapter() throws Exception {
        var buffer = new PcmBuffer(24000);
        var samples = new short[24000];
        java.util.Arrays.fill(samples, (short)10000);
        buffer.offer(samples);
        try (var stream = new PcmAudioStream(buffer)) {
            stream.setOcclusion(Occlusion.fromPaths(0, 5, 5, false));
            for (int chunk = 0; chunk < 4; chunk++) {
                var pcm = stream.read(9600);
                while (pcm.hasRemaining()) assertEquals(0, pcm.getShort());
            }
            assertTrue(buffer.queuedSamples() > 0, "Silence must come from occlusion rather than underrun");
        }
    }

    @Test
    void capsReadsAndDoesNotKeepPlayingAfterClose() throws Exception {
        PcmAudioStream stream = new PcmAudioStream(new PcmBuffer(4));
        assertEquals(9600, stream.read(96000).remaining());
        assertThrows(IllegalArgumentException.class, () -> stream.read(3));
        stream.close();
        assertNull(stream.read(9600));
    }

    @Test
    void producerClosureEndsTheSoundStreamInsteadOfPlayingSilenceForever() throws Exception {
        var buffer = new PcmBuffer(960);
        buffer.offer(new short[]{1000, -1000});
        try (var stream = new PcmAudioStream(buffer)) {
            assertFalse(stream.isClosed());
            buffer.close();
            assertTrue(stream.isClosed());
            assertNull(stream.read(9600));
        }
    }
}
