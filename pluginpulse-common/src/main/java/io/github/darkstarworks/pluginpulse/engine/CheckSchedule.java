package io.github.darkstarworks.pluginpulse.engine;

/**
 * When the next automatic update check is due. A success waits one interval; each
 * failure in a row doubles the wait, up to a day (or the interval, if that is longer),
 * and a site that names its own wait is never asked sooner.
 */
final class CheckSchedule {

    static final long MAX_BACKOFF_MS = 24L * 60 * 60 * 1000;

    private final long intervalMs;
    private long nextDueMs;
    private int failures;

    CheckSchedule(long intervalMs, long firstDueMs) {
        this.intervalMs = intervalMs;
        this.nextDueMs = firstDueMs;
    }

    synchronized boolean due(long nowMs) {
        return nowMs >= nextDueMs;
    }

    /** A check that answered at {@code checkedMs}, now or remembered from before a restart. */
    synchronized void succeeded(long checkedMs) {
        failures = 0;
        nextDueMs = checkedMs + intervalMs;
    }

    /** @return true when this failure starts a run of failures */
    synchronized boolean failed(long nowMs, long siteWaitMs) {
        failures++;
        nextDueMs = nowMs + Math.max(backoffMs(), Math.max(0L, siteWaitMs));
        return failures == 1;
    }

    synchronized long backoffMs() {
        long cap = Math.max(intervalMs, MAX_BACKOFF_MS);
        int doublings = Math.max(0, failures - 1);
        if (doublings >= 62 || intervalMs > (cap >> doublings)) return cap;
        return Math.min(cap, intervalMs << doublings);
    }

    synchronized int failures() {
        return failures;
    }

    synchronized long nextDueMs() {
        return nextDueMs;
    }
}
