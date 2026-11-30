package radio.spacia;

import org.slf4j.LoggerFactory;

/** Makes premature client shutdown distinguishable from a completed game-test run. */
public final class GameTestCompletion {
    public static void passed(Class<?> test) {
        LoggerFactory.getLogger("Spatial Radio tests").info("Passed {}", test.getName());
    }

    private GameTestCompletion() {}
}
