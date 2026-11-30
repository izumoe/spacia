package radio.spacia;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SpatialRadio {
    private static final Logger LOGGER = LoggerFactory.getLogger("Spatial Radio");

    public static void initialize() {
        LOGGER.info("Spatial Radio initialized");
    }

    private SpatialRadio() {}
}
