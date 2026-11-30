package radio.spacia.server.ingest;

import java.io.IOException;
import java.net.URI;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import radio.spacia.media.OpusFrame;

/** Server-owned bounded media workers. Closing a playback interrupts socket reads immediately. */
public final class IngestService implements AutoCloseable {
    private final ThreadPoolExecutor workers;
    private final Set<Playback> active = new HashSet<>();
    private final Supplier<SecureHttpStream> sources;
    private final int maxActive;
    private boolean closed;

    public IngestService(int maxActive) { this(maxActive, SecureHttpStream::new); }
    IngestService(int maxActive, Supplier<SecureHttpStream> sources) {
        if (maxActive < 1 || maxActive > 16) throw new IllegalArgumentException("Expected 1 to 16 media workers");
        this.sources = sources;
        this.maxActive = maxActive;
        workers = new ThreadPoolExecutor(maxActive, maxActive, 10, TimeUnit.SECONDS, new ArrayBlockingQueue<>(maxActive), r -> {
            var thread = new Thread(r, "spatial-radio-ingest"); thread.setDaemon(true); return thread;
        });
        workers.allowCoreThreadTimeOut(true);
    }
    public synchronized Playback start(URI uri, Consumer<OpusFrame> output) {
        SecureHttpStream.validateUri(uri);
        if (closed) throw new IllegalStateException("Ingest service is closed");
        if (active.size() >= maxActive) throw new RejectedExecutionException("Active station limit reached");
        var playback = new Playback(this, sources.get()); active.add(playback);
        try {
            playback.task = workers.submit(() -> {
                synchronized (IngestService.this) {
                    if (playback.cancelled) return;
                    playback.started = true;
                }
                IOException failure = null;
                try (var source = playback.source; var input = source.open(uri)) {
                    AudioTranscoder.transcode(input, output);
                } catch (Exception | LinkageError e) {
                    failure = new IOException("Audio ingest failed: " + e.getClass().getSimpleName());
                } finally {
                    synchronized (IngestService.this) { active.remove(playback); }
                }
                if (failure == null) playback.completion.complete(null);
                else playback.completion.completeExceptionally(failure);
            });
        } catch (RejectedExecutionException e) {
            active.remove(playback); playback.close(); throw e;
        }
        return playback;
    }
    @Override public synchronized void close() {
        if (closed) return; closed = true;
        for (var playback : Set.copyOf(active)) playback.close();
        workers.shutdownNow(); active.clear();
    }
    public static final class Playback implements AutoCloseable {
        private final IngestService owner;
        private final SecureHttpStream source;
        private final CompletableFuture<Void> completion = new CompletableFuture<>();
        private Future<?> task;
        private boolean started;
        private boolean cancelled;
        private Playback(IngestService owner, SecureHttpStream source) { this.owner = owner; this.source = source; }
        public CompletableFuture<Void> completion() { return completion; }
        public String title() { return completion.isDone() ? "" : source.title(); }
        @Override public void close() {
            completion.cancel(false);
            synchronized (owner) {
                cancelled = true;
                // Queued work has no worker finally block to release its admission slot.
                if (!started) owner.active.remove(this);
            }
            try { source.close(); } catch (IOException ignored) { }
            var future = task;
            if (future != null) {
                future.cancel(true);
                owner.workers.remove((Runnable)future);
            }
        }
    }
}
