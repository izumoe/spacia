package radio.spacia.client.audio;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SoundPhysicsBridgeTest {
    @Test
    void missingOptionalModKeepsBuiltInAcousticsAvailable() {
        assertFalse(SoundPhysicsBridge.active());
    }
}
