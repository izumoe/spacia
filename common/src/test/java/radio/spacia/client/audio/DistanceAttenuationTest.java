package radio.spacia.client.audio;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DistanceAttenuationTest {
    @Test
    void fadesSmoothlyFromTheSourceToTheRangeBoundary() {
        assertEquals(1f, DistanceAttenuation.gain(0, 48));
        assertEquals(0.5f, DistanceAttenuation.gain(24, 48));
        assertEquals(0f, DistanceAttenuation.gain(48, 48));
        assertEquals(0f, DistanceAttenuation.gain(100, 48));
        float previous = 1f;
        for (int distance = 1; distance <= 48; distance++) {
            float gain = DistanceAttenuation.gain(distance, 48);
            assertTrue(gain <= previous && gain >= 0);
            previous = gain;
        }
    }

    @Test
    void rejectsInvalidDistancesAndRanges() {
        for (double invalid : new double[]{-1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> DistanceAttenuation.gain(invalid, 48));
        }
        assertThrows(IllegalArgumentException.class, () -> DistanceAttenuation.gain(0, 0));
    }
}
