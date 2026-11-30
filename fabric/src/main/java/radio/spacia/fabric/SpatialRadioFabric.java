package radio.spacia.fabric;

import net.fabricmc.api.ModInitializer;
import radio.spacia.SpatialRadio;

public final class SpatialRadioFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        SpatialRadio.initialize();
    }
}
