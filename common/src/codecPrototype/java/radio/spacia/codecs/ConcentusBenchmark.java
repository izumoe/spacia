package radio.spacia.codecs;

import com.sun.management.ThreadMXBean;
import io.github.jaredmdobson.concentus.OpusEncoder;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.lwjgl.system.MemoryStack;
import static org.lwjgl.util.opus.Opus.*;

/** End-to-end codec calls on independent station workers; synthetic music is not a listening test. */
public final class ConcentusBenchmark {
    private static final ThreadMXBean THREADS = (ThreadMXBean)ManagementFactory.getThreadMXBean();
    private static final short[][] MUSIC = music();
    private static final int WARMUP_FRAMES = 1000;
    private static volatile long consumed;

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.ROOT);
        if (!THREADS.isThreadCpuTimeSupported() || !THREADS.isThreadAllocatedMemorySupported()) {
            throw new IllegalStateException("Benchmark requires thread CPU and allocation counters");
        }
        THREADS.setThreadCpuTimeEnabled(true);
        THREADS.setThreadAllocatedMemoryEnabled(true);
        int frames = args.length == 0 ? 1000 : Integer.parseInt(args[0]);
        if (frames < 100) throw new IllegalArgumentException("Use at least 100 measured frames per stream");
        System.out.printf("Java %s; %s %s; processors=%d%n", System.getProperty("java.runtime.version"),
                System.getProperty("os.name"), System.getProperty("os.arch"), Runtime.getRuntime().availableProcessors());
        System.out.printf("Concentus io.github.jaredmdobson:concentus:1.0.2; native=%s%n", opus_get_version_string());
        System.out.printf("Workload: deterministic nonstationary harmonics/noise/transients; 48000 Hz stereo; 960 samples/20 ms; 96000 bit/s; VBR=1; constrainedVBR=1; warmup=%d frames/worker; measured=%d frames/worker%n", WARMUP_FRAMES, frames);
        System.out.println("Analysis: Concentus requested=true (runs at complexity >=7); native=library default; this does not establish perceptual quality parity");
        System.out.println("codec,operation,complexity,streams,calls,cpu_us_per_frame,allocated_bytes_per_frame,p50_us,p95_us,p99_us,max_us,wall_realtime_factor,cpu_core_equivalents");
        for (int complexity : new int[]{10, 5}) {
            byte[][] packets = packets(complexity);
            for (int streams : new int[]{1, 4, 16}) {
                for (boolean encoding : new boolean[]{true, false}) {
                    run(false, encoding, complexity, streams, frames, packets);
                    run(true, encoding, complexity, streams, frames, packets);
                }
            }
        }
        if (consumed == Long.MIN_VALUE) throw new AssertionError("Unreachable benchmark checksum");
    }

    private static void run(boolean managed, boolean encoding, int complexity, int streams, int frames, byte[][] packets) throws Exception {
        var ready = new CountDownLatch(streams);
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(streams)) {
            var futures = new java.util.ArrayList<java.util.concurrent.Future<Measurement>>(streams);
            for (int station = 0; station < streams; station++) {
                int index = station;
                futures.add(workers.submit(() -> measure(managed, encoding, complexity, frames, packets, index, ready, start)));
            }
            if (!ready.await(120, TimeUnit.SECONDS)) {
                start.countDown();
                throw new IllegalStateException("Benchmark workers did not finish warming up");
            }
            long wallStarted = System.nanoTime();
            start.countDown();
            long cpu = 0, allocated = 0;
            long[] durations = new long[streams * frames];
            int offset = 0;
            for (var future : futures) {
                var measurement = future.get(120, TimeUnit.SECONDS);
                cpu += measurement.cpu(); allocated += measurement.allocated();
                consumed ^= measurement.checksum();
                System.arraycopy(measurement.durations(), 0, durations, offset, frames);
                offset += frames;
            }
            long wall = System.nanoTime() - wallStarted;
            Arrays.sort(durations);
            int calls = streams * frames;
            double audioSeconds = frames * 0.02;
            System.out.printf("%s,%s,%d,%d,%d,%.3f,%.1f,%.3f,%.3f,%.3f,%.3f,%.5f,%.5f%n",
                    managed ? "concentus" : "libopus", encoding ? "encode" : "decode", complexity, streams, calls,
                    cpu / (double)calls / 1000, allocated / (double)calls, percentile(durations,0.5) / 1000.0,
                    percentile(durations,0.95) / 1000.0, percentile(durations,0.99) / 1000.0,
                    durations[durations.length - 1] / 1000.0, wall / 1e9 / audioSeconds, cpu / 1e9 / audioSeconds);
            System.out.flush();
        }
    }

    private static Measurement measure(boolean managed, boolean encoding, int complexity, int frames, byte[][] packets,
            int station, CountDownLatch ready, CountDownLatch start) throws Exception {
        try (var javaEncoder = managed && encoding ? new OpusCodec.Encoder(2, 96000) : null;
             var nativeEncoder = !managed && encoding ? new NativeOpusCodec.Encoder(2, 96000) : null;
             var javaDecoder = managed && !encoding ? new OpusCodec.Decoder(2) : null;
             var nativeDecoder = !managed && !encoding ? new NativeOpusCodec.Decoder(2) : null) {
            if (nativeEncoder != null) configureNative(nativeEncoder, complexity);
            if (javaEncoder != null) configureManaged(javaEncoder, complexity);
            long checksum = 0;
            for (int frame = 0; frame < WARMUP_FRAMES; frame++) {
                int index = (frame + station) % MUSIC.length;
                if (encoding) {
                    byte[] packet = managed ? javaEncoder.encode(MUSIC[index]) : nativeEncoder.encode(MUSIC[index]);
                    checksum += packet.length + packet[0];
                } else {
                    short[] pcm = managed ? javaDecoder.decode(packets[index]) : nativeDecoder.decode(packets[index]);
                    checksum += pcm[pcm.length / 2];
                }
            }
            long[] durations = new long[frames];
            ready.countDown(); start.await();
            long thread = Thread.currentThread().threadId();
            long allocatedStart = THREADS.getThreadAllocatedBytes(thread);
            long cpuStart = THREADS.getCurrentThreadCpuTime();
            for (int frame = 0; frame < frames; frame++) {
                int index = (frame + WARMUP_FRAMES + station) % MUSIC.length;
                long began = System.nanoTime();
                if (encoding) {
                    byte[] packet = managed ? javaEncoder.encode(MUSIC[index]) : nativeEncoder.encode(MUSIC[index]);
                    durations[frame] = System.nanoTime() - began;
                    checksum += packet.length + packet[0];
                } else {
                    short[] pcm = managed ? javaDecoder.decode(packets[index]) : nativeDecoder.decode(packets[index]);
                    durations[frame] = System.nanoTime() - began;
                    checksum += pcm[pcm.length / 2];
                }
            }
            long cpu = THREADS.getCurrentThreadCpuTime() - cpuStart;
            long allocated = THREADS.getThreadAllocatedBytes(thread) - allocatedStart;
            return new Measurement(durations, cpu, allocated, checksum);
        } finally { ready.countDown(); }
    }

    private static void configureNative(NativeOpusCodec.Encoder encoder, int complexity) throws Exception {
        // Tune the reference encoder without exposing benchmark settings in production.
        var handle = NativeOpusCodec.Encoder.class.getDeclaredField("handle");
        handle.setAccessible(true);
        long address = handle.getLong(encoder);
        check(opus_encoder_ctl(address, OPUS_SET_COMPLEXITY(complexity)));
        check(opus_encoder_ctl(address, OPUS_SET_VBR(1)));
        check(opus_encoder_ctl(address, OPUS_SET_VBR_CONSTRAINT(1)));
        try (var stack = MemoryStack.stackPush()) {
            var actual = stack.mallocInt(1);
            check(opus_encoder_ctl(address, OPUS_GET_COMPLEXITY(actual)));
            if (actual.get(0) != complexity) throw new IllegalStateException("Native complexity mismatch");
            check(opus_encoder_ctl(address, OPUS_GET_VBR(actual)));
            if (actual.get(0) != 1) throw new IllegalStateException("Native VBR mismatch");
            check(opus_encoder_ctl(address, OPUS_GET_VBR_CONSTRAINT(actual)));
            if (actual.get(0) != 1) throw new IllegalStateException("Native constrained VBR mismatch");
        }
    }

    private static void configureManaged(OpusCodec.Encoder encoder, int complexity) throws Exception {
        // Production uses complexity 10; only the comparison varies this setting.
        var field = OpusCodec.Encoder.class.getDeclaredField("encoder");
        field.setAccessible(true);
        var configured = (OpusEncoder)field.get(encoder);
        configured.setComplexity(complexity);
        if (configured.getComplexity() != complexity) throw new IllegalStateException("Managed complexity mismatch");
    }

    private static void check(int result) {
        if (result < 0) throw new IllegalStateException("Native encoder control failed: " + result);
    }

    private static byte[][] packets(int complexity) throws Exception {
        byte[][] packets = new byte[MUSIC.length][];
        try (var encoder = new NativeOpusCodec.Encoder(2, 96000)) {
            configureNative(encoder, complexity);
            for (int frame = 0; frame < packets.length; frame++) packets[frame] = encoder.encode(MUSIC[frame]);
        }
        return packets;
    }

    private static short[][] music() {
        short[][] frames = new short[128][1920];
        var random = new Random(173);
        for (int frame = 0; frame < frames.length; frame++) for (int sample = 0; sample < 960; sample++) {
            double time = (frame * 960L + sample) / 48000.0;
            double envelope = 0.35 + 0.65 * Math.pow(Math.sin(Math.PI * time * 2.3), 2);
            double transientGain = Math.exp(-((frame * 960 + sample) % 7900) / 350.0);
            double noise = random.nextDouble() * 2 - 1;
            frames[frame][sample * 2] = (short)Math.round(envelope * (7000 * Math.sin(2 * Math.PI * 220 * time)
                    + 3500 * Math.sin(2 * Math.PI * (660 + 45 * Math.sin(time * 4)) * time)
                    + 1800 * Math.sin(2 * Math.PI * 3100 * time)) + (1800 + 6000 * transientGain) * noise);
            frames[frame][sample * 2 + 1] = (short)Math.round(envelope * (6000 * Math.sin(2 * Math.PI * 330 * time)
                    + 4200 * Math.sin(2 * Math.PI * (990 + 65 * Math.cos(time * 3)) * time)
                    + 1600 * Math.sin(2 * Math.PI * 5700 * time)) - (1800 + 5000 * transientGain) * noise);
        }
        return frames;
    }

    private static long percentile(long[] values, double fraction) { return values[Math.max(0, (int)Math.ceil(values.length * fraction) - 1)]; }
    private record Measurement(long[] durations, long cpu, long allocated, long checksum) {}
    private ConcentusBenchmark() {}
}
