package radio.spacia.client.audio;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SpeakerDirectivityTest {
    @Test
    void facesAllSixteenAnglesAndLeavesMultiroomOmnidirectional() {
        for (int direction = 0; direction < 16; direction++) {
            double angle = direction * Math.PI / 8;
            double x = Math.sin(angle), z = -Math.cos(angle);
            assertEquals(1, SpeakerDirectivity.gain(direction, x, 0, z));
            assertEquals(0.15f, SpeakerDirectivity.gain(direction, -x, 0, -z));
            assertEquals(0.575f, SpeakerDirectivity.gain(direction, -z, 0, x), 0.00001f);
            assertEquals(1, SpeakerDirectivity.gain(-1, -x, 100, -z));
            assertEquals(SpeakerDirectivity.gain(direction, x, 0, z), SpeakerDirectivity.gain(direction, x * 30, 0, z * 30));
            assertEquals(SpeakerDirectivity.gain(direction, x, 0, z), SpeakerDirectivity.gain(direction, Math.sin(angle + 2 * Math.PI), 0, -Math.cos(angle + 2 * Math.PI)));
        }
    }

    @Test
    void smoothlyTransitionsBetweenTheFrontAndRearCones() {
        float previous = 1;
        for (int degrees = 0; degrees <= 180; degrees++) {
            double radians = Math.toRadians(degrees);
            float gain = SpeakerDirectivity.gain(4, Math.cos(radians), 0, Math.sin(radians));
            assertTrue(gain <= previous + 0.00001f && previous - gain < 0.03f);
            if (degrees <= 60) assertEquals(1, gain, 0.00001f);
            if (degrees >= 120) assertEquals(0.15f, gain, 0.00001f);
            previous = gain;
        }
        assertEquals(0.575f, SpeakerDirectivity.gain(4, 0, 1, 0), 0.00001f);
        assertEquals(1, SpeakerDirectivity.gain(0, 0, 0, 0));
    }

    @Test
    void rejectsInvalidDirectionsAndCoordinates() {
        assertThrows(IllegalArgumentException.class, () -> SpeakerDirectivity.gain(-2, 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> SpeakerDirectivity.gain(16, 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> SpeakerDirectivity.gain(0, Double.NaN, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> SpeakerDirectivity.gain(-1, 0, Double.POSITIVE_INFINITY, 0));
    }
}
