package io.github.darkstarworks.pluginpulse.source;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * Shared HTTP client for all sources. Sends a unique identifying User-Agent
 * (required by Modrinth, good citizenship everywhere else) and turns
 * rate-limit responses into {@link RateLimitedException}, so the updater waits
 * as long as the site asks.
 */
public final class HttpSupport {

    private final HttpClient client;
    private final String userAgent;

    public HttpSupport(String userAgent) {
        this.userAgent = userAgent;
        this.client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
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
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(20))
                .header("User-Agent", userAgent)
                .GET();
        headers.forEach(builder::header);
        HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        int status = response.statusCode();
        if (status / 100 != 2) {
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
        return response.body();
    }

    /**
     * How long the site asks us to wait, in seconds: 0 when it only says the limit
     * is used up, -1 when the refusal is not a rate limit.
     */
    static long waitSeconds(HttpResponse<?> response) {
        String retryAfter = response.headers().firstValue("Retry-After").orElse(null);
        if (retryAfter != null) {
            try {
                return Math.max(0L, Long.parseLong(retryAfter.trim()));
            } catch (NumberFormatException ignored) {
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

    /** Abort every request in flight and refuse new ones. Called when the host plugin shuts down. */
    public void shutdownNow() {
        client.shutdownNow();
    }
}
