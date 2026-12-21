package io.github.darkstarworks.pluginpulse.source;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;

/**
 * Shared HTTP client for all sources. Sends a unique identifying User-Agent
 * (required by Modrinth, good citizenship everywhere else), follows redirects
 * safely without leaking credentials across origins or downgrading HTTPS to HTTP,
 * caps response sizes, and turns rate-limit responses into
 * {@link RateLimitedException}, so the updater waits as long as the site asks.
 */
public final class HttpSupport {

    static final int MAX_REDIRECTS = 5;
    static final int MAX_TEXT_BYTES = 10 * 1024 * 1024; // 10 MiB

    /**
     * Reusable {@link HttpClient} wrapper so a companion managing many plugins
     * shares one connection pool and selector thread instead of creating one per
     * target. Call {@link #close()} only when the owning plugin shuts down.
     */
    public static final class SharedClient implements AutoCloseable {
        final HttpClient client;

        public SharedClient() {
            this.client = newHttpClient();
        }

        @Override
        public void close() {
            client.shutdownNow();
        }
    }

    private final HttpClient client;
    private final boolean ownsClient;
    private final String userAgent;
    private final Set<CompletableFuture<?>> inFlight = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    public HttpSupport(String userAgent) {
        this.userAgent = userAgent;
        this.client = newHttpClient();
        this.ownsClient = true;
    }

    public HttpSupport(String userAgent, SharedClient shared) {
        this.userAgent = userAgent;
        this.client = shared.client;
        this.ownsClient = false;
    }

    private static HttpClient newHttpClient() {
        return HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public String userAgent() {
        return userAgent;
    }

    /** GET a text resource. Throws {@link IOException} on any non-2xx status. */
    public String get(String url) throws IOException, InterruptedException {
        return get(url, Map.of());
    }

    public String get(String url, Map<String, String> headers) throws IOException, InterruptedException {
        HttpResponse<InputStream> response = sendFollowingRedirects(
                url, headers, Duration.ofSeconds(20));
        try (InputStream in = response.body()) {
            int status = response.statusCode();
            if (status / 100 != 2) {
                throwForStatus(status, response, url);
            }
            return readTextBounded(in, MAX_TEXT_BYTES, url);
        }
    }

    /**
     * Stream a binary resource to {@code target}, refusing responses larger than
     * {@code maxBytes} and deleting {@code target} on failure.
     */
    public void download(String url, Map<String, String> headers, Path target, long maxBytes)
            throws IOException, InterruptedException {
        HttpResponse<InputStream> response = sendFollowingRedirects(
                url, headers, Duration.ofMinutes(5));
        try (InputStream in = response.body()) {
            int status = response.statusCode();
            if (status / 100 != 2) {
                Files.deleteIfExists(target);
                throwForStatus(status, response, url);
            }
            long total = 0L;
            try (OutputStream out = Files.newOutputStream(target)) {
                byte[] buf = new byte[8192];
                int read;
                while ((read = in.read(buf)) != -1) {
                    if (closed || Thread.currentThread().isInterrupted()) {
                        throw new InterruptedException("Download cancelled");
                    }
                    total += read;
                    if (maxBytes > 0 && total > maxBytes) {
                        throw new IOException("Download exceeds maximum allowed size of "
                                + maxBytes + " bytes from " + url);
                    }
                    out.write(buf, 0, read);
                }
            } catch (IOException | InterruptedException e) {
                Files.deleteIfExists(target);
                throw e;
            }
        }
    }

    private HttpResponse<InputStream> sendFollowingRedirects(
            String initialUrl, Map<String, String> initialHeaders, Duration timeout)
            throws IOException, InterruptedException {
        URI current = validateUri(initialUrl);
        Map<String, String> headers = initialHeaders == null ? Map.of() : initialHeaders;

        for (int hops = 0; ; hops++) {
            if (closed) {
                throw new IOException("HTTP client is shut down");
            }
            HttpRequest.Builder builder = HttpRequest.newBuilder(current)
                    .timeout(timeout)
                    .header("User-Agent", userAgent)
                    .GET();
            headers.forEach(builder::header);

            CompletableFuture<HttpResponse<InputStream>> future =
                    client.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
            inFlight.add(future);
            if (closed) {
                inFlight.remove(future);
                future.cancel(true);
                throw new IOException("HTTP client is shut down");
            }
            HttpResponse<InputStream> response;
            try {
                response = future.get();
            } catch (InterruptedException e) {
                future.cancel(true);
                Thread.currentThread().interrupt();
                throw e;
            } catch (CancellationException e) {
                throw new InterruptedException("Request cancelled");
            } catch (ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof IOException io) throw io;
                if (cause instanceof InterruptedException ie) throw ie;
                if (cause instanceof RuntimeException re) throw re;
                if (cause instanceof Error err) throw err;
                throw new IOException(cause != null ? cause.getMessage() : e.getMessage(), cause);
            } finally {
                inFlight.remove(future);
            }

            int status = response.statusCode();
            if (!isRedirect(status)) {
                return response;
            }

            closeQuietly(response.body());
            if (hops >= MAX_REDIRECTS) {
                throw new IOException("Too many redirects (more than " + MAX_REDIRECTS + ") from " + initialUrl);
            }
            String location = response.headers().firstValue("Location").orElse(null);
            if (location == null || location.isBlank()) {
                throw new IOException("HTTP " + status + " redirect missing Location header from " + current);
            }
            URI resolved;
            try {
                resolved = current.resolve(location.trim());
            } catch (IllegalArgumentException e) {
                throw new IOException("Invalid redirect Location header '" + location + "' from " + current, e);
            }
            URI next = validateUri(resolved.toString());
            if ("https".equalsIgnoreCase(current.getScheme()) && "http".equalsIgnoreCase(next.getScheme())) {
                throw new IOException("Refused insecure redirect from HTTPS to HTTP: " + next);
            }
            if (!sameOrigin(current, next)) {
                // Drop every caller-supplied header (Authorization, X-License-Key, Cookie, etc.)
                // when hopping to another origin.
                headers = Map.of();
            }
            current = next;
        }
    }

    private static URI validateUri(String raw) throws IOException {
        URI uri;
        try {
            uri = URI.create(raw);
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid URL: " + raw, e);
        }
        String scheme = uri.getScheme();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
            throw new IOException("Refused unsupported URL scheme: " + raw);
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IOException("URL is missing a host: " + raw);
        }
        return uri;
    }

    private static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    private static boolean sameOrigin(URI a, URI b) {
        String schemeA = a.getScheme().toLowerCase(Locale.ROOT);
        String schemeB = b.getScheme().toLowerCase(Locale.ROOT);
        if (!schemeA.equals(schemeB)) return false;
        if (!a.getHost().equalsIgnoreCase(b.getHost())) return false;
        return effectivePort(a, schemeA) == effectivePort(b, schemeB);
    }

    private static int effectivePort(URI uri, String scheme) {
        int port = uri.getPort();
        if (port > 0) return port;
        return "https".equals(scheme) ? 443 : 80;
    }

    private String readTextBounded(InputStream in, int maxBytes, String url)
            throws IOException, InterruptedException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int read;
        while ((read = in.read(buf)) != -1) {
            if (closed || Thread.currentThread().isInterrupted()) {
                throw new InterruptedException("Request cancelled");
            }
            total += read;
            if (total > maxBytes) {
                throw new IOException("Response exceeds maximum allowed size of " + maxBytes + " bytes from " + url);
            }
            out.write(buf, 0, read);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static void throwForStatus(int status, HttpResponse<?> response, String url) throws IOException {
        if (status == 429 || status == 403) {
            long waitSeconds = waitSeconds(response);
            if (waitSeconds >= 0) {
                throw new RateLimitedException("HTTP " + status + " (rate limited"
                        + (waitSeconds > 0 ? ", retry after " + waitSeconds + "s" : "") + ") from " + url,
                        waitSeconds);
            }
        }
        throw new IOException("HTTP " + status + " from " + url);
    }

    private static void closeQuietly(InputStream in) {
        if (in == null) return;
        try {
            in.close();
        } catch (IOException ignored) {
            // closing discarded redirect body
        }
    }

    /**
     * How long the site asks us to wait, in seconds: 0 when it only says the limit
     * is used up, -1 when the refusal is not a rate limit.
     */
    static long waitSeconds(HttpResponse<?> response) {
        String retryAfter = response.headers().firstValue("Retry-After").orElse(null);
        if (retryAfter != null) {
            String trimmed = retryAfter.trim();
            try {
                return Math.max(0L, Long.parseLong(trimmed));
            } catch (NumberFormatException ignored) {
                // Might be an HTTP-date (RFC 1123).
            }
            try {
                long targetMs = ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME)
                        .toInstant().toEpochMilli();
                long deltaSeconds = (targetMs - System.currentTimeMillis() + 999L) / 1000L;
                return Math.max(0L, deltaSeconds);
            } catch (DateTimeParseException ignored) {
                return 0L;
            }
        }
        String remaining = response.headers().firstValue("X-RateLimit-Remaining").orElse(null);
        if (!"0".equals(remaining)) return -1L;
        String reset = response.headers().firstValue("X-RateLimit-Reset").orElse(null);
        if (reset != null) {
            try {
                // GitHub sends the moment the limit resets (epoch seconds), Modrinth the seconds left.
                long value = Long.parseLong(reset.trim());
                long left = value > 1_000_000_000L ? value - System.currentTimeMillis() / 1000L : value;
                return Math.max(0L, left);
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return 0L;
    }

    /** A site refused the request because too many were made; {@link #waitSeconds()} says how long to hold off. */
    public static final class RateLimitedException extends IOException {
        private final long waitSeconds;

        public RateLimitedException(String message, long waitSeconds) {
            super(message);
            this.waitSeconds = waitSeconds;
        }

        public long waitSeconds() {
            return waitSeconds;
        }
    }

    /** The underlying client, for streaming downloads. */
    public HttpClient client() {
        return client;
    }

    /** Abort every request in flight for this instance. Shuts down the client only if owned. */
    public void shutdownNow() {
        closed = true;
        for (CompletableFuture<?> future : inFlight) {
            future.cancel(true);
        }
        inFlight.clear();
        if (ownsClient) {
            client.shutdownNow();
        }
    }
}
