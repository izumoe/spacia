package radio.spacia.codecprofile;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import net.fabricmc.api.ModInitializer;

/** Test-only wall-clock windows around the real dedicated server and rendering client. */
public final class CodecProfileMod implements ModInitializer {
    private static final String CODEC = System.getProperty("spatialradio.profile.codec", "native");
    private static final AtomicLong NATIVE_ENCODE = new AtomicLong(), NATIVE_DECODE = new AtomicLong();
    private static final AtomicLong MANAGED_ENCODE = new AtomicLong(), MANAGED_DECODE = new AtomicLong();
    private static final AtomicLong TIMELINE_CLEARS = new AtomicLong();
    private static volatile Window active;
    private Path directory;
    private String previousLabel = "";

    public static boolean managed() { return CODEC.equals("concentus"); }
    public static boolean profileActive() { return active != null; }

    @Override public void onInitialize() {
        if (!CODEC.equals("native") && !managed()) throw new IllegalArgumentException("Unsupported profile codec: " + CODEC);
        directory = Path.of(System.getProperty("spatialradio.profile.directory"));
        try { Files.createDirectories(directory); }
        catch (java.io.IOException failure) { throw new IllegalStateException("Cannot create profile directory", failure); }
        var controller = Executors.newSingleThreadScheduledExecutor(task -> {
            var thread = new Thread(task, "Spatial Radio codec profile");
            thread.setDaemon(true);
            return thread;
        });
        controller.scheduleAtFixedRate(this::poll, 0, 100, TimeUnit.MILLISECONDS);
    }

    public static void encoded(boolean managed) {
        (managed ? MANAGED_ENCODE : NATIVE_ENCODE).incrementAndGet();
    }

    public static void decoded(boolean managed) {
        (managed ? MANAGED_DECODE : NATIVE_DECODE).incrementAndGet();
    }

    public static void clearedTimeline() { TIMELINE_CLEARS.incrementAndGet(); }

    public static void frame(boolean valid) {
        var window = active;
        if (window != null) window.frames.frame(System.nanoTime(), valid);
    }

    private void poll() {
        try {
            var window = active;
            long now = System.nanoTime();
            if (window != null) {
                if (now >= window.deadline) {
                    active = null;
                    write("profile-result.json", window.result(now));
                } else if (now >= window.nextHeapPoll) {
                    window.heapPeak = Math.max(window.heapPeak, heap());
                    window.nextHeapPoll = now + TimeUnit.SECONDS.toNanos(1);
                }
                return;
            }
            var control = directory.resolve("profile-start.json");
            if (!Files.exists(control)) return;
            var request = JsonParser.parseString(Files.readString(control)).getAsJsonObject();
            String label = request.get("label").getAsString();
            if (label.equals(previousLabel)) return;
            previousLabel = label;
            int seconds = request.get("seconds").getAsInt();
            if (seconds < 5 || seconds > 180) throw new IllegalArgumentException("Profile requires 5 to 180 seconds");
            window = new Window(label, seconds);
            write("profile-started.json", window.identity());
            active = window;
        } catch (Exception failure) {
            active = null;
            var result = new JsonObject();
            result.addProperty("label", previousLabel);
            result.addProperty("error", failure.toString());
            try { write("profile-result.json", result); }
            catch (java.io.IOException ignored) { throw new IllegalStateException("Cannot write codec profile failure", failure); }
        }
    }

    private void write(String name, JsonObject content) throws java.io.IOException {
        var temporary = directory.resolve(name + ".tmp");
        Files.writeString(temporary, content.toString());
        Files.move(temporary, directory.resolve(name), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static long heap() { return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed(); }

    private static long gc(boolean time) {
        long total = 0;
        for (var collector : ManagementFactory.getGarbageCollectorMXBeans()) {
            long value = time ? collector.getCollectionTime() : collector.getCollectionCount();
            if (value >= 0) total += value;
        }
        return total;
    }

    private static final class Window {
        final String label;
        final FrameWindow frames = new FrameWindow(65536);
        final long startedAtMillis = System.currentTimeMillis(), began = System.nanoTime();
        final long deadline;
        final long nativeEncode = NATIVE_ENCODE.get(), nativeDecode = NATIVE_DECODE.get();
        final long managedEncode = MANAGED_ENCODE.get(), managedDecode = MANAGED_DECODE.get();
        final long clears = TIMELINE_CLEARS.get(), collections = gc(false), gcMillis = gc(true);
        final long heapStart = heap();
        long heapPeak = heapStart, nextHeapPoll = began + TimeUnit.SECONDS.toNanos(1);

        Window(String label, int seconds) {
            this.label = label;
            deadline = began + TimeUnit.SECONDS.toNanos(seconds);
        }

        JsonObject identity() {
            var result = new JsonObject();
            result.addProperty("label", label);
            result.addProperty("codec", CODEC);
            result.addProperty("pid", ProcessHandle.current().pid());
            result.addProperty("startedAtMillis", startedAtMillis);
            return result;
        }

        JsonObject result(long now) {
            var result = identity();
            result.addProperty("elapsedSeconds", (now - began) / 1e9);
            long managedEncodes = MANAGED_ENCODE.get() - managedEncode;
            long managedDecodes = MANAGED_DECODE.get() - managedDecode;
            result.addProperty("encodeCalls", NATIVE_ENCODE.get() - nativeEncode + managedEncodes);
            result.addProperty("decodeCalls", NATIVE_DECODE.get() - nativeDecode + managedDecodes);
            result.addProperty("managedEncodeCalls", managedEncodes);
            result.addProperty("managedDecodeCalls", managedDecodes);
            result.addProperty("timelineClears", TIMELINE_CLEARS.get() - clears);
            long heapEnd = heap();
            result.addProperty("heapStartBytes", heapStart);
            result.addProperty("heapEndBytes", heapEnd);
            result.addProperty("heapPeakBytes", Math.max(heapPeak, heapEnd));
            result.addProperty("gcCollections", gc(false) - collections);
            result.addProperty("gcMillis", gc(true) - gcMillis);
            var sample = frames.finish();
            var timing = new JsonObject();
            timing.addProperty("count", sample.count());
            timing.addProperty("p50Millis", sample.p50Nanos() / 1e6);
            timing.addProperty("p95Millis", sample.p95Nanos() / 1e6);
            timing.addProperty("p99Millis", sample.p99Nanos() / 1e6);
            timing.addProperty("maxMillis", sample.maxNanos() / 1e6);
            timing.addProperty("over16Millis", sample.over16Millis());
            timing.addProperty("over33Millis", sample.over33Millis());
            timing.addProperty("over50Millis", sample.over50Millis());
            timing.addProperty("over100Millis", sample.over100Millis());
            timing.addProperty("invalidFrames", sample.invalidFrames());
            timing.addProperty("overflowFrames", sample.overflowFrames());
            result.add("frames", timing);
            return result;
        }
    }
}
