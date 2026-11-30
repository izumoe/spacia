package radio.spacia.client.audio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OcclusionFilterTest {
    @Test
    void clearPathsPreserveEverySample() {
        var filter = new OcclusionFilter();
        var pcm = tone(4000, 9600);
        byte[] expected = new byte[pcm.remaining()]; pcm.duplicate().get(expected);
        filter.process(pcm);
        byte[] actual = new byte[pcm.remaining()]; pcm.get(actual);
        assertArrayEquals(expected, actual);
    }

    @Test
    void ordinaryWallsMuffleHighFrequenciesMoreThanLowFrequencies() {
        double low = filteredEnergy(200), high = filteredEnergy(6000);
        assertTrue(low > 500, "Ordinary walls should still transmit sound");
        assertTrue(high < low * 0.3, "The wall must remove treble, not only lower volume");
    }

    @Test
    void woolBecomesExactlySilentAndOpeningRestoresSoundSmoothly() {
        var filter = new OcclusionFilter();
        filter.setOcclusion(Occlusion.fromPaths(0, 5, 5, false));
        var blocked = tone(440, 48000);
        filter.process(blocked);
        for (int i = 20000; i < 48000; i++) assertEquals(0, blocked.getShort(i * 2));
        filter.setOcclusion(Occlusion.CLEAR);
        var opening = ByteBuffer.allocate(20000).order(ByteOrder.nativeOrder());
        while (opening.hasRemaining()) opening.putShort((short)10000);
        opening.flip(); filter.process(opening);
        assertTrue(Math.abs(opening.getShort(0)) < 10);
        assertEquals(10000, opening.getShort(19998));
        for (int i = 2; i < opening.limit(); i += 2) assertTrue(Math.abs(opening.getShort(i) - opening.getShort(i - 2)) < 10);
    }

    @Test
    void gapsLeakSoundAndExternalPhysicsKeepsWoolSilencingWithoutDoubleMuffling() {
        var sample = Occlusion.fromPaths(3, 1, 5, false);
        assertEquals(0.41f, sample.gain(), 0.00001f);
        var external = Occlusion.fromPaths(3, 1, 5, true);
        assertEquals(0.8f, external.gain(), 0.00001f);
        assertEquals(0, Occlusion.fromPaths(0, 5, 5, true).gain());
        assertEquals(1, Occlusion.fromPaths(5, 0, 5, true).gain());
        assertThrows(IllegalArgumentException.class, () -> Occlusion.fromPaths(1, 1, 1, false));
        assertThrows(IllegalArgumentException.class, () -> Occlusion.fromPaths(0, 0, 0, false));
    }

    @Test
    void aSourceStartingBehindWoolNeverLeaksItsFirstSamples() {
        var filter = new OcclusionFilter();
        filter.setOcclusion(Occlusion.fromPaths(0, 5, 5, false));
        var pcm = tone(440, 9600);
        filter.process(pcm);
        while (pcm.hasRemaining()) assertEquals(0, pcm.getShort());
    }

    @Test
    void closingAWoolBarrierFadesToSilenceAcrossAudioBuffers() {
        var filter = new OcclusionFilter();
        var pcm = ByteBuffer.allocate(1920).order(ByteOrder.nativeOrder());
        while (pcm.hasRemaining()) pcm.putShort((short)10000);
        pcm.flip(); filter.process(pcm);
        filter.setOcclusion(Occlusion.fromPaths(0, 5, 5, false));
        int previous = 10000;
        for (int buffer = 0; buffer < 6; buffer++) {
            pcm.clear();
            while (pcm.hasRemaining()) pcm.putShort((short)10000);
            pcm.flip(); filter.process(pcm);
            while (pcm.hasRemaining()) {
                int sample = pcm.getShort();
                assertTrue(sample <= previous && previous - sample < 10);
                previous = sample;
            }
        }
        assertEquals(0, previous);
    }

    private static double filteredEnergy(int frequency) {
        var filter = new OcclusionFilter();
        filter.setOcclusion(Occlusion.fromPaths(5, 0, 5, false));
        var pcm = tone(frequency, 48000); filter.process(pcm);
        double energy = 0;
        for (int i = 10000; i < 48000; i++) energy += Math.abs(pcm.getShort(i * 2));
        return energy / 38000;
    }

    private static ByteBuffer tone(int frequency, int samples) {
        var pcm = ByteBuffer.allocate(samples * 2).order(ByteOrder.nativeOrder());
        for (int i = 0; i < samples; i++) pcm.putShort((short)(10000 * Math.sin(2 * Math.PI * frequency * i / 48000)));
        return pcm.flip();
    }
}
