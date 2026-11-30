package radio.spacia.client.audio;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MusicDuckingTest {
    @Test
    void fadesMusicDownAndRestoresItWhenRadioBecomesSilent() {
        var ducking = new MusicDucking();
        assertEquals(1, ducking.gain());
        ducking.tick(1);
        assertTrue(ducking.gain() < 1 && ducking.gain() > 0.2f);
        for (int i = 0; i < 3; i++) ducking.tick(1);
        assertEquals(0.2f, ducking.gain(), 0.00001f);
        ducking.tick(0);
        assertTrue(ducking.gain() > 0.2f && ducking.gain() < 1);
        for (int i = 0; i < 20; i++) ducking.tick(0);
        assertEquals(1, ducking.gain());
    }

    @Test
    void quietRadiosCauseLessReductionAndRetargetWithoutJumping() {
        var ducking = new MusicDucking();
        for (int i = 0; i < 20; i++) ducking.tick(0.5f);
        assertEquals(0.6f, ducking.gain(), 0.00001f);
        ducking.tick(1);
        assertTrue(ducking.gain() < 0.6f && ducking.gain() > 0.2f);
        float before = ducking.gain();
        ducking.tick(0);
        assertTrue(ducking.gain() > before && ducking.gain() < 1);
    }

    @Test
    void resetsGainAndRejectsInvalidAudibility() {
        var ducking = new MusicDucking();
        for (int i = 0; i < 20; i++) ducking.tick(1);
        ducking.reset();
        assertEquals(1, ducking.gain());
        for (float value : new float[]{-1, 1.01f, Float.NaN, Float.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> ducking.tick(value));
        }
        assertEquals(1, ducking.gain());
    }
}
