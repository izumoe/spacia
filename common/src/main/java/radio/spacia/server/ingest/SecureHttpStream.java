package radio.spacia.server.ingest;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.function.Predicate;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.ManagedHttpClientConnectionFactory;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.config.Http1Config;
import org.apache.hc.core5.io.CloseMode;
import org.apache.hc.core5.util.Timeout;

/** One cancellable stream; DNS policy is applied inside the actual connection resolver. */
public final class SecureHttpStream implements AutoCloseable {
    private final CloseableHttpClient client;
    private volatile HttpGet request;
    private volatile ClassicHttpResponse response;
    private volatile boolean closed;
    private volatile String title = "";

    public SecureHttpStream() { this(PublicAddressPolicy::isPublic); }
    SecureHttpStream(Predicate<InetAddress> addressPolicy) {
        var resolver = new DnsResolver() {
            @Override public InetAddress[] resolve(String host) throws UnknownHostException {
                InetAddress[] addresses = InetAddress.getAllByName(host);
                if (addresses.length == 0) throw new UnknownHostException("No upstream address");
                for (var address : addresses) if (!addressPolicy.test(address)) throw new UnknownHostException("Upstream destination is not public");
                return addresses;
            }
            @Override public String resolveCanonicalHostname(String host) { return host; }
        };
        var manager = PoolingHttpClientConnectionManagerBuilder.create()
                .setDnsResolver(resolver)
                .setMaxConnTotal(1).setMaxConnPerRoute(1)
                .setDefaultConnectionConfig(ConnectionConfig.custom().setConnectTimeout(Timeout.ofSeconds(5)).setSocketTimeout(Timeout.ofSeconds(10)).build())
                .setConnectionFactory(ManagedHttpClientConnectionFactory.builder().http1Config(Http1Config.custom().setMaxHeaderCount(64).setMaxLineLength(8192).build()).build())
                .build();
        client = HttpClients.custom().setConnectionManager(manager).disableRedirectHandling().disableAutomaticRetries()
                .disableCookieManagement().disableContentCompression()
                .setDefaultRequestConfig(RequestConfig.custom().setResponseTimeout(Timeout.ofSeconds(10)).setConnectionRequestTimeout(Timeout.ofSeconds(5)).build()).build();
    }
    public static void validateUri(URI uri) {
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                || uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null
                || uri.getPort() == 0 || uri.getPort() < -1 || uri.getPort() > 65535 || uri.toASCIIString().length() > 4096)
            throw new IllegalArgumentException("Expected a public HTTP(S) stream URL without credentials or fragment");
    }
    public InputStream open(URI uri) throws IOException {
        title = "";
        try { return openValidated(uri); }
        catch (IOException | RuntimeException e) {
            synchronized (this) {
                var current = response;
                if (current != null) {
                    var pending = request; if (pending != null) pending.cancel();
                    try { current.close(); } catch (IOException ignored) { } response = null;
                }
                if (closed) throw new IOException("Ingest is closed");
            }
            throw e;
        }
    }
    private InputStream openValidated(URI uri) throws IOException {
        if (response != null) {
            var pending = request; if (pending != null) pending.cancel();
            response.close(); response = null;
        }
        for (int redirects = 0; redirects <= 5; redirects++) {
            validateUri(uri);
            if (closed) throw new IOException("Ingest is closed");
            var get = new HttpGet(uri); request = get;
            get.setHeader("Accept-Encoding", "identity"); get.setHeader("Icy-MetaData", "1");
            ClassicHttpResponse current;
            try { current = client.executeOpen(null, get, null); }
            catch (IOException e) { throw new IOException("Upstream connection failed"); }
            response = current;
            if (closed) { current.close(); throw new IOException("Ingest is closed"); }
            int status = current.getCode();
            if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                var location = current.getFirstHeader("Location");
                if (location == null) throw new IOException("Upstream redirect has no location");
                try { uri = uri.resolve(location.getValue()); }
                catch (IllegalArgumentException e) { throw new IOException("Invalid upstream redirect"); }
                get.cancel(); current.close(); response = null; continue;
            }
            if (status != 200 || current.getEntity() == null) throw new IOException("Upstream HTTP status " + status);
            var encoding = current.getFirstHeader("Content-Encoding");
            if (encoding != null && !encoding.getValue().toLowerCase(Locale.ROOT).equals("identity")) throw new IOException("Unsupported content encoding");
            InputStream audio = new RateLimitedInputStream(current.getEntity().getContent());
            var metaint = current.getFirstHeader("icy-metaint");
            if (metaint != null) {
                try { audio = new IcyAudioInputStream(audio, Integer.parseInt(metaint.getValue()), value -> {
                    synchronized (this) { if (!closed && request == get) title = value; }
                }); }
                catch (IllegalArgumentException e) { throw new IOException("Invalid ICY interval"); }
            }
            return audio;
        }
        throw new IOException("Too many upstream redirects");
    }
    public String title() { return title; }
    @Override public synchronized void close() throws IOException {
        if (closed) return;
        closed = true; title = "";
        // Shutdown must finish before cancellation releases its lease back to the pool.
        try { client.close(CloseMode.IMMEDIATE); }
        finally { var current = request; if (current != null) current.cancel(); }
    }
    /** Allows bursts up to 256 KiB, then bounds sustained upstream input to 1 MiB/s. */
    private static final class RateLimitedInputStream extends FilterInputStream {
        private final long start = System.nanoTime();
        private long bytes;
        RateLimitedInputStream(InputStream in) { super(in); }
        private void count(int read) throws IOException {
            if (read > 0) bytes += read;
            if (bytes > 262144 + (System.nanoTime() - start) / 1000 * 1048576 / 1000000) throw new IOException("Upstream bandwidth limit exceeded");
        }
        @Override public int read() throws IOException { int b = in.read(); count(b < 0 ? 0 : 1); return b; }
        @Override public int read(byte[] b, int off, int len) throws IOException { int n = in.read(b, off, Math.min(len, 8192)); count(n); return n; }
        @Override public long skip(long length) throws IOException {
            long skipped = in.skip(Math.min(length, 8192)); count((int)skipped); return skipped;
        }
    }
}
