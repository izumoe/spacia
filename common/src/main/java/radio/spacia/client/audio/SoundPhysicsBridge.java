package radio.spacia.client.audio;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Optional public-API bridge; no Sound Physics code or dependency is bundled. */
public final class SoundPhysicsBridge {
    private static final Logger LOGGER = LoggerFactory.getLogger("Spatial Radio");
    private static final Handles HANDLES = findHandles();
    private static volatile boolean failed;

    public static boolean active() {
        if (HANDLES == null || failed) return false;
        try { return Boolean.TRUE.equals((Object)HANDLES.enabled.invokeExact()); }
        catch (Throwable error) { disable(error); return false; }
    }

    /** Called only on Minecraft's sound executor, for the radio's own OpenAL source. */
    public static void update(int source, Vec3 position) {
        if (!active()) return;
        try {
            // Sound Physics already refreshes the source when its global moving-sound option is on.
            if (Boolean.TRUE.equals((Object)HANDLES.movingUpdates.invokeExact())) return;
            HANDLES.process.invokeExact(source, position.x, position.y, position.z, SoundSource.BLOCKS, PcmSound.ID);
        } catch (Throwable error) { disable(error); }
    }

    private static Handles findHandles() {
        try {
            ClassLoader loader = SoundPhysicsBridge.class.getClassLoader();
            Object config = Class.forName("com.sonicether.soundphysics.SoundPhysicsMod", false, loader).getField("CONFIG").get(null);
            Class<?> physics = Class.forName("com.sonicether.soundphysics.SoundPhysics", false, loader);
            MethodType signature = MethodType.methodType(Vec3.class, int.class, double.class, double.class, double.class, SoundSource.class, Identifier.class);
            MethodHandle process = MethodHandles.publicLookup().findStatic(physics, "processSound", signature)
                    .asType(signature.changeReturnType(void.class));
            return new Handles(process, configGetter(config, "enabled"), configGetter(config, "updateMovingSounds"));
        } catch (ClassNotFoundException absent) {
            return null;
        } catch (ReflectiveOperationException | LinkageError incompatible) {
            LOGGER.warn("Sound Physics integration unavailable; using built-in radio acoustics", incompatible);
            return null;
        }
    }

    private static MethodHandle configGetter(Object config, String name) throws ReflectiveOperationException {
        var field = config.getClass().getField(name);
        Object entry = field.get(config);
        return MethodHandles.publicLookup().unreflect(field.getType().getMethod("get")).bindTo(entry)
                .asType(MethodType.methodType(Object.class));
    }

    private static synchronized void disable(Throwable error) {
        if (error instanceof VirtualMachineError fatal) throw fatal;
        if (failed) return;
        failed = true;
        LOGGER.warn("Sound Physics integration failed; using built-in radio acoustics", error);
    }

    private record Handles(MethodHandle process, MethodHandle enabled, MethodHandle movingUpdates) {}
    private SoundPhysicsBridge() {}
}
