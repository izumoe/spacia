package radio.spacia.neoforge;

import net.neoforged.fml.common.Mod;
import radio.spacia.SpatialRadio;

@Mod("spatial_radio")
public final class SpatialRadioNeoForge {
    public SpatialRadioNeoForge() {
        SpatialRadio.initialize();
    }
}
