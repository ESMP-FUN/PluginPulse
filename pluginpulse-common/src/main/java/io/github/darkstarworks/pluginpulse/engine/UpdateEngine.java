package io.github.darkstarworks.pluginpulse.engine;

import io.github.darkstarworks.pluginpulse.UpdateCheckResult;
import io.github.darkstarworks.pluginpulse.UpdateInfo;
import io.github.darkstarworks.pluginpulse.UpdateMode;
import io.github.darkstarworks.pluginpulse.download.BackupManager;
import io.github.darkstarworks.pluginpulse.download.DownloadPipeline;
import io.github.darkstarworks.pluginpulse.i18n.MessageResolver;
import io.github.darkstarworks.pluginpulse.notify.NoticeTemplates;
import io.github.darkstarworks.pluginpulse.source.HttpSupport;
import io.github.darkstarworks.pluginpulse.source.SourceContext;
import io.github.darkstarworks.pluginpulse.source.UpdateSource;
import io.github.darkstarworks.pluginpulse.state.IgnoreStore;
import io.github.darkstarworks.pluginpulse.state.PendingUpdateStore;
import io.github.darkstarworks.pluginpulse.version.Version;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The platform-neutral update logic: checking, holding, staging, restoring and
 * the update subcommand. Each server platform subclasses it with its own
 * scheduler, messaging and file locations.
 *
 * @param <S> the platform's command sender type
 */
public abstract class UpdateEngine<S> {

    /** Actions the update subcommand understands, for tab completion. */
    public static final List<String> ACTIONS =
            List.of("check", "download", "apply", "ignore", "unignore", "restore", "status");

    private final String pluginName;
    private final String currentVersion;
    private final List<UpdateSource> sources;
    private final UpdateMode mode;
    private final Duration checkInterval;
    private final Duration minimumReleaseAge;
    private final String permission;
    private final String commandRoot;
    private final String applyCommand;
    private final String track;
    private final String changelogUrl;
    private final String serverVersion;
    private final boolean requireHash;
    private final int backupRetention;
    protected final MessageResolver messages;
    private final HttpSupport http;
    private final Path stateDir;
    private final IgnoreStore state;
    private final PendingUpdateStore pendingStore;

    private volatile UpdateInfo pendingUpdate;
    /** Found, but still settling in, deliberately kept out of {@link #pendingUpdate}. */
    private volatile UpdateInfo heldUpdate;
    private volatile long heldUntilEpochMs;
    private volatile String heldLoggedVersion;
    private volatile UpdateCheckResult lastResult;
    private volatile Map<String, String> downloadHeaders = Map.of();
    private volatile String stagedVersion;
    private final AtomicBoolean staging = new AtomicBoolean();
    private final AtomicBoolean applying = new AtomicBoolean();
    /** One check at a time; the schedule is only touched by whoever holds this. */
    private final AtomicBoolean checking = new AtomicBoolean();
    private final String cacheKey;
    private volatile CheckSchedule schedule;
    private volatile IgnoreStore.Cached startupCache;
    /** The newest version already announced on its own; later checks don't repeat it. */
    private volatile String announcedVersion;
    /** A version the automatic download failed on; it is not retried by itself this run. */
    private volatile String stageFailedVersion;
    private volatile String changelogVersion;
    private volatile String changelogText;
    private volatile boolean stopped;
    private Runnable cancelPeriodic;

    protected UpdateEngine(EngineSettings s, Path dataDirectory, Logger logger) {
        this.pluginName = s.pluginName();
        this.currentVersion = s.currentVersion();
        this.sources = s.sources();
        this.mode = s.mode();
        this.checkInterval = s.checkInterval();
        this.minimumReleaseAge = s.minimumReleaseAge();
        this.permission = s.permission();
        this.commandRoot = s.commandRoot();
        this.applyCommand = s.applyCommand();
        this.track = s.track();
        this.changelogUrl = s.changelogUrl();
        this.serverVersion = s.serverVersion();
        this.requireHash = s.requireHash();
        this.backupRetention = s.backupRetention();
        this.messages = s.messages();
        String contact = s.userAgentContact() != null ? " (" + s.userAgentContact() + ")" : "";
        String userAgent = "pluginpulse/" + s.pluginName() + "/" + s.currentVersion() + contact;
        this.http = s.sharedClient() != null
                ? new HttpSupport(userAgent, s.sharedClient())
                : new HttpSupport(userAgent);
        this.stateDir = dataDirectory.resolve("pluginpulse");
        this.state = new IgnoreStore(stateDir.resolve("state.json"), logger);
        this.pendingStore = new PendingUpdateStore(stateDir.resolve("pending-update.json"), logger);
        StringBuilder key = new StringBuilder()
                .append(s.currentVersion()).append('|').append(s.serverVersion()).append('|').append(s.track());
        for (UpdateSource source : sources) key.append('|').append(source.cacheKey());
        this.cacheKey = key.toString();
        this.schedule = new CheckSchedule(checkInterval.toMillis(), 0L);
    }

    // ==== Platform hooks ====

    protected abstract Logger logger();

    /** False once the server has turned the plugin off. */
    protected abstract boolean pluginEnabled();

    /** The jar the plugin is running from. */
    protected abstract Path currentJar();

    /** Where a downloaded jar waits to be put in place, under the live jar's filename. */
    protected abstract Path stagingFolder();

    protected abstract void runAsync(Runnable task);

    /** @return a handle that cancels the task */
    protected abstract Runnable runAsyncRepeating(Runnable task, Duration delay, Duration period);

    /** Run where the platform's sender and player API is safe to use. */
    protected abstract void runGlobal(Runnable task);

    protected abstract boolean hasPermission(S sender, String permission);

    protected abstract void sendPlain(S sender, String message);

    /** Raw Minecraft/platform locale tag for {@code sender}, or {@code null} for console or unknown. */
    protected String senderLocale(S sender) {
        return null;
    }

    /** True when the platform renders MiniMessage tags for players. */
    protected boolean useRichFormatting() {
        return false;
    }

    /** Escape an untrusted argument for rich output (defaults to plain sanitization). */
    protected String escapeRichArg(String value) {
        return NoticeTemplates.safePlain(value);
    }

    /** Send a localized message using {@link #messages} when configured, else {@code fallback}. */
    protected void sendFormatted(S sender, String key, String fallback,
                                 Map<String, String> rawArgs, Map<String, String> trustedArgs) {
        if (messages == null) {
            Map<String, String> merged = new java.util.LinkedHashMap<>();
            if (rawArgs != null) rawArgs.forEach((k, v) -> merged.put(k, NoticeTemplates.safePlain(v)));
            if (trustedArgs != null) merged.putAll(trustedArgs);
            sendPlain(sender, MessageResolver.replacePlaceholders(fallback, merged));
            return;
        }
        sendPlain(sender, messages.formatPlain(
                key, fallback, senderLocale(sender), rawArgs, trustedArgs, NoticeTemplates::stripTags));
    }

    protected abstract S console();

    /** Run {@code action} for every online player holding the update permission. */
    protected abstract void forEachAdmin(Consumer<S> action);

    protected abstract void noticeAvailable(S sender, UpdateInfo info);

    protected abstract void noticeAvailableConsole(UpdateInfo info);

    protected abstract void noticeStaged(S sender, UpdateInfo info, boolean canReload);

    protected abstract void noticeStagedConsole(UpdateInfo info, boolean canReload);

    /** What this server runs, so sources skip downloads made for other platforms. */
    protected abstract SourceConfig.Platform platform();

    /** "restart the server" or "restart the proxy", lower case. */
    protected abstract String restartPhrase();

    /** What to check when a staged update never got put in place. */
    protected abstract String stagedNotAppliedHint();

    /** Null when an in-place reload could run now, otherwise why not. */
    protected String reloadRefusal() {
        return "this platform can't swap a plugin while it runs.";
    }

    /** Whether a reload engine is configured at all. */
    protected boolean hasReloadEngine() {
        return false;
    }

    /** Swap the running plugin for {@code stagedJar}. Called via {@link #runGlobal}. */
    protected void reload(Path stagedJar, Path backupJar) throws Exception {
        throw new UnsupportedOperationException("reload");
    }

    // ==== Lifecycle ====

    /** How often the schedule is looked at; a look that finds nothing due costs nothing. */
    private static final Duration TICK = Duration.ofMinutes(1);

    /**
     * Reconcile last boot's staged update and begin periodic checks. A check that
     * answered less than one interval ago, before a restart or reload, is reused
     * instead of asking the source again.
     */
    public void start() {
        processPendingMarker();
        // Small startup delay + jitter so fleets of servers don't check in lockstep.
        long delayMs = 5_000L + ThreadLocalRandom.current().nextLong(0, 10_000L);
        // The first tick only runs after the delay, so it is due straight away.
        schedule = new CheckSchedule(checkInterval.toMillis(), System.currentTimeMillis());
        IgnoreStore.Cached cached = state.cached(cacheKey, checkInterval.toMillis());
        if (cached != null) {
            schedule.succeeded(cached.checkedEpochMs());
            startupCache = cached;
        }
        cancelPeriodic = runAsyncRepeating(() -> guarded(this::tick), Duration.ofMillis(delayMs), TICK);
    }

    private void tick() {
        IgnoreStore.Cached cached = startupCache;
        if (cached != null) {
            startupCache = null;
            if (!checking.compareAndSet(false, true)) return;
            try {
                UpdateSource source = cached.sourceIndex() < sources.size() ? sources.get(cached.sourceIndex()) : null;
                if (source != null) downloadHeaders = source.downloadHeaders();
                handleResult(evaluate(cached.info()), true, null);
            } finally {
                checking.set(false);
            }
            return;
        }
        long now = System.currentTimeMillis();
        if (schedule.due(now)) {
            runCheck(true, null);
            return;
        }
        if (heldUpdate != null && now >= heldUntilEpochMs) {
            if (!checking.compareAndSet(false, true)) return;
            try {
                UpdateInfo currentHeld = heldUpdate;
                if (currentHeld != null && System.currentTimeMillis() >= heldUntilEpochMs) {
                    handleResult(evaluate(currentHeld), true, null);
                }
            } finally {
                checking.set(false);
            }
        }
    }

    /** Stop checking and abort any request in flight. */
    public void stop() {
        stopped = true;
        http.shutdownNow();
        if (cancelPeriodic != null) {
            cancelPeriodic.run();
            cancelPeriodic = null;
        }
    }

    public boolean isStopped() {
        return stopped;
    }

    /**
     * Run a background step. Once the plugin is shutting down the server has
     * closed its jar, so a step that was already running can fail to load a
     * class or schedule a follow-up; that is expected then and dropped.
     */
    private void guarded(Runnable step) {
        if (stopped) return;
        try {
            step.run();
        } catch (RuntimeException | LinkageError e) {
            if (isActive()) throw e;
        }
    }

    private boolean isActive() {
        return !stopped && pluginEnabled();
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private String formatEngineText(String key, String fallback, String locale, boolean rich,
                                    Map<String, String> rawArgs, Map<String, String> trustedArgs) {
        if (messages == null) {
            Map<String, String> merged = new java.util.LinkedHashMap<>();
            if (rawArgs != null) rawArgs.forEach((k, v) -> merged.put(k, NoticeTemplates.safePlain(v)));
            if (trustedArgs != null) merged.putAll(trustedArgs);
            return MessageResolver.replacePlaceholders(fallback, merged);
        }
        if (rich && useRichFormatting()) {
            return messages.formatEscaped(key, fallback, locale, rawArgs, trustedArgs, this::escapeRichArg);
        }
        return messages.formatPlain(key, fallback, locale, rawArgs, trustedArgs, NoticeTemplates::stripTags);
    }

    private void sendEngineMessage(S sender, boolean englishOnly, String key, String fallback,
                                   Map<String, String> rawArgs, Map<String, String> trustedArgs) {
        if (englishOnly) {
            Map<String, String> merged = new java.util.LinkedHashMap<>();
            if (rawArgs != null) rawArgs.forEach((k, v) -> merged.put(k, NoticeTemplates.safePlain(v)));
            if (trustedArgs != null) merged.putAll(trustedArgs);
            sendPlain(sender, MessageResolver.replacePlaceholders(fallback, merged));
            return;
        }
        sendFormatted(sender, key, fallback, rawArgs, trustedArgs);
    }

    private String formatRawArg(String value, boolean rich, boolean englishOnly) {
        if (englishOnly || messages == null || !(rich && useRichFormatting())) {
            return NoticeTemplates.safePlain(value);
        }
        return escapeRichArg(value);
    }

    private String formattedError(Throwable error, String locale, boolean rich, boolean englishOnly) {
        return formattedErrorMessage(error != null ? error.getMessage() : null, locale, rich, englishOnly);
    }

    private String formattedErrorMessage(String message, String locale, boolean rich, boolean englishOnly) {
        if (message != null && !message.isBlank()) {
            return formatRawArg(message, rich, englishOnly);
        }
        if (englishOnly || messages == null) {
            return "unknown error";
        }
        return formatEngineText("engine.unknown-error", "unknown error", locale, rich, Map.of(), Map.of());
    }

    private enum StageStatus {
        ALREADY_IN_PROGRESS,
        DOWNLOADED,
        FAILED
    }

    private record StageOutcome(StageStatus status, String errorMessage) {
    }

    // ==== Subcommand ====

    /**
     * Handle the arguments after {@code update}: check (default), download,
     * apply, ignore, unignore, restore, status.
     *
     * @return false when the sender lacks the update permission
     */
    public boolean handle(S sender, String[] args) {
        if (!hasPermission(sender, permission)) {
            return false;
        }
        String action = args.length == 0 ? "check" : args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "check" -> checkNow(sender);
            case "download", "install" -> downloadAndStage(sender);
            case "ignore" -> {
                if (args.length < 2) {
                    sendFormatted(sender, "engine.usage-ignore", "Usage: update ignore <version>", Map.of(), Map.of());
                } else {
                    ignoreVersion(args[1]);
                    sendFormatted(sender, "engine.ignored-version",
                            "Ignoring version {version} (until a newer release).",
                            Map.of("version", args[1]), Map.of());
                }
            }
            case "unignore" -> {
                if (args.length < 2) {
                    sendFormatted(sender, "engine.usage-unignore", "Usage: update unignore <version>", Map.of(), Map.of());
                } else {
                    unignoreVersion(args[1]);
                    sendFormatted(sender, "engine.unignored-version",
                            "No longer ignoring version {version}.",
                            Map.of("version", args[1]), Map.of());
                }
            }
            case "restore" -> restoreBackup(sender);
            case "apply", "reload" -> applyNow(sender);
            case "status" -> sendFormatted(sender, "engine.status-prefix", "Status: {status}",
                    Map.of(), Map.of("status", statusLine(senderLocale(sender), useRichFormatting())));
            default -> sendFormatted(sender, "engine.unknown-action",
                    "Unknown update action. Try: check, download, apply, ignore <version>, unignore <version>, restore, status",
                    Map.of(), Map.of());
        }
        return true;
    }

    // ==== Check ====

    /** Manual check (e.g. from a command). Reports the outcome to {@code sender}. */
    public void checkNow(S sender) {
        if (stopped) return;
        if (checking.get()) {
            sendFormatted(sender, "engine.check-running",
                    "{plugin}: a check is already running. Try again in a moment.",
                    Map.of("plugin", pluginName), Map.of());
            return;
        }
        runAsync(() -> guarded(() -> runCheck(false, result -> runGlobal(() -> {
            String locale = senderLocale(sender);
            boolean rich = useRichFormatting();
            switch (result.status()) {
                case UPDATE_AVAILABLE -> {
                    if (mode == UpdateMode.AUTO_STAGE
                            && result.info().version().equalsIgnoreCase(stagedVersion)) {
                        // Already staged and announced (or hot-reloaded) during the check.
                        return;
                    }
                    noticeAvailable(sender, result.info());
                }
                case HELD -> {
                    String notice = holdNotice(locale, rich);
                    sendFormatted(sender, "engine.check-held", "{plugin}: {notice}",
                            Map.of("plugin", pluginName), Map.of("notice", notice == null ? "" : notice));
                }
                case IGNORED -> sendFormatted(sender, "engine.check-ignored",
                        "{plugin}: the latest version, {latest}, is on your ignore list. You have {current}.",
                        Map.of("plugin", pluginName, "latest", result.info().version(), "current", currentVersion),
                        Map.of());
                case UP_TO_DATE -> sendFormatted(sender, "engine.check-up-to-date",
                        "{plugin} is up to date ({current}).",
                        Map.of("plugin", pluginName, "current", currentVersion), Map.of());
                case FAILED -> sendFormatted(sender, "engine.check-failed",
                        "{plugin}: the update check failed: {error}",
                        Map.of("plugin", pluginName),
                        Map.of("error", formattedError(result.error(), locale, rich, false)));
            }
        }))));
    }

    /**
     * Reconcile the staged-update marker on boot: if we're now running the
     * staged version the update applied; otherwise the staged jar never got
     * swapped in (or keeps failing) and we warn rather than re-stage forever.
     */
    private void processPendingMarker() {
        PendingUpdateStore.Pending pending = pendingStore.load();
        if (pending == null) return;
        if (Version.parse(pending.stagedVersion(), track).compareTo(Version.parse(currentVersion, track)) == 0) {
            logger().info("Update to " + pending.stagedVersion() + " applied successfully."
                    + (pending.backupPath() != null ? " Previous version backed up at " + pending.backupPath() : ""));
            pendingStore.clear();
            return;
        }
        if (pending.bootId() != 0L && pending.bootId() == PendingUpdateStore.currentBootId()) {
            // Same JVM process (companion reload): the server has not restarted yet.
            stagedVersion = pending.stagedVersion();
            return;
        }
        int attempts = pending.attempts() + 1;
        pendingStore.save(new PendingUpdateStore.Pending(
                pending.stagedVersion(), pending.backupPath(), attempts, PendingUpdateStore.currentBootId()));
        stagedVersion = pending.stagedVersion();
        logger().warning("A staged update to " + pending.stagedVersion() + " has not applied after "
                + attempts + " boot(s); still running " + currentVersion + ". " + stagedNotAppliedHint());
    }

    private void runCheck(boolean notify, Consumer<UpdateCheckResult> callback) {
        if (!checking.compareAndSet(false, true)) return;
        try {
            handleResult(doCheck(), notify, callback);
        } finally {
            checking.set(false);
        }
    }

    private void handleResult(UpdateCheckResult result, boolean notify, Consumer<UpdateCheckResult> callback) {
        lastResult = result;
        if (result.status() == UpdateCheckResult.Status.HELD) {
            // Newer, but still settling in: no notice, no auto-stage. Kept aside so
            // /status can explain the wait and an admin can still force the install.
            UpdateInfo info = result.info();
            pendingUpdate = null;
            heldUpdate = info;
            if (!info.version().equalsIgnoreCase(heldLoggedVersion)) {
                heldLoggedVersion = info.version();
                logger().info("Version " + info.version() + " is out, but it is being left alone "
                        + "for now: new releases have to be available for " + minimumReleaseAge.toHours()
                        + " hour(s) before this server takes them.");
            }
            if (callback != null) callback.accept(result);
            return;
        }
        heldUpdate = null;
        if (result.status() == UpdateCheckResult.Status.UPDATE_AVAILABLE) {
            UpdateInfo info = result.info();
            pendingUpdate = info;
            boolean autoStage = mode == UpdateMode.AUTO_STAGE && !info.version().equalsIgnoreCase(stageFailedVersion);
            if (autoStage) {
                // Auto-stage owns its own messaging (and, when safe, the install),
                // so it replaces the generic "update available" notice.
                // A download an admin started by hand is still running: leave it to finish.
                if (!info.version().equalsIgnoreCase(stagedVersion) && !staging.get()) {
                    logger().info("Auto-staging update " + info.version() + "...");
                    StageOutcome outcome = stage(info);
                    logger().info(stageConsoleMessage(info, outcome));
                    if (info.version().equalsIgnoreCase(stagedVersion)) {
                        announcedVersion = info.version();
                        if (canHotReloadNow()) {
                            applyNow(console(), true); // true hands-off: no restart; automatic console stays English
                        } else {
                            announceStaged(info);
                        }
                    } else {
                        stageFailedVersion = info.version();
                        logger().warning("Version " + info.version() + " will not be downloaded again by itself "
                                + "until the next restart. Use the download command to try again.");
                    }
                }
            } else if (notify && mode.atLeast(UpdateMode.NOTIFY)
                    && !info.version().equalsIgnoreCase(announcedVersion)) {
                // Once per version: admins who join later still hear about it.
                announcedVersion = info.version();
                noticeAvailableConsole(info);
                forEachAdmin(admin -> noticeAvailable(admin, info));
            }
        } else {
            pendingUpdate = null;
        }
        if (callback != null) callback.accept(result);
    }

    private UpdateCheckResult doCheck() {
        Exception lastError = null;
        SourceContext ctx = new SourceContext(http, track, logger(), serverVersion, platform().modrinthLoaders());
        for (int i = 0; i < sources.size(); i++) {
            UpdateSource source = sources.get(i);
            if (stopped) break;
            try {
                UpdateInfo info = source.fetchLatest(ctx);
                // Authenticated sources carry their headers over to the download
                // (a private GitHub repo's Bearer token, a store's licence key, ...).
                downloadHeaders = source.downloadHeaders();
                if (isNewer(info) && !state.isIgnored(info.version())) info = withChangelogOverride(ctx, info);
                state.recordCheck(cacheKey, i, info);
                boolean wasFailing = schedule.failures() > 0;
                schedule.succeeded(System.currentTimeMillis());
                if (wasFailing && isActive()) logger().info("Update checks are working again.");
                return evaluate(info);
            } catch (Exception e) {
                lastError = e;
                logger().log(Level.FINE, "Update source '" + source.name() + "' failed: " + e.getMessage());
            }
        }
        if (lastError == null) return UpdateCheckResult.failed(null);
        long siteWaitMs = 0L;
        if (lastError instanceof HttpSupport.RateLimitedException limited) {
            long maxWaitSeconds = CheckSchedule.MAX_BACKOFF_MS / 1000L;
            long cappedSeconds = Math.min(Math.max(0L, limited.waitSeconds()), maxWaitSeconds);
            siteWaitMs = cappedSeconds * 1000L;
        }
        boolean firstFailure = schedule.failed(System.currentTimeMillis(), siteWaitMs);
        if (isActive()) {
            String message = "Update check failed: " + lastError.getMessage()
                    + ". Trying again by itself in about "
                    + waitText(schedule.nextDueMs() - System.currentTimeMillis()) + ".";
            if (firstFailure) {
                logger().warning(message + " This warning is shown once until a check works again.");
            } else {
                logger().fine(message);
            }
        }
        return UpdateCheckResult.failed(lastError);
    }

    static String waitText(long ms) {
        long minutes = Math.max(1L, Math.round(ms / 60_000.0));
        if (minutes < 90) return minutes + (minutes == 1 ? " minute" : " minutes");
        long hours = Math.round(minutes / 60.0);
        return hours + (hours == 1 ? " hour" : " hours");
    }

    private boolean isNewer(UpdateInfo info) {
        return Version.parse(info.version(), track).isNewerThan(Version.parse(currentVersion, track));
    }

    /** What a found release means for this server. */
    private UpdateCheckResult evaluate(UpdateInfo info) {
        if (!isNewer(info)) {
            return UpdateCheckResult.upToDate();
        }
        if (state.isIgnored(info.version())) {
            return UpdateCheckResult.ignored(info);
        }
        long readyAt = readyAtEpochMs(info);
        if (readyAt > System.currentTimeMillis()) {
            heldUntilEpochMs = readyAt;
            return UpdateCheckResult.held(info);
        }
        return UpdateCheckResult.available(info);
    }

    /**
     * The moment this release may be acted on, per the optional settle-in time.
     * The publisher's release timestamp is the clock when a source provides one;
     * otherwise we fall back to when this server first saw the version, which
     * can only ever make the wait longer, never shorter.
     */
    private long readyAtEpochMs(UpdateInfo info) {
        if (minimumReleaseAge == null || minimumReleaseAge.isZero() || minimumReleaseAge.isNegative()) {
            return 0L;
        }
        long releasedAt = info.publishedEpochMs() > 0 ? info.publishedEpochMs() : state.firstSeenEpochMs();
        if (releasedAt <= 0) releasedAt = System.currentTimeMillis();
        return releasedAt + minimumReleaseAge.toMillis();
    }

    private UpdateInfo withChangelogOverride(SourceContext ctx, UpdateInfo info) {
        if (changelogUrl == null) return info;
        try {
            String text = info.version().equalsIgnoreCase(changelogVersion) ? changelogText : null;
            if (text == null) {
                text = ctx.http().get(changelogUrl).trim();
                changelogText = text;
                changelogVersion = info.version();
            }
            return new UpdateInfo(info.version(), text, info.downloadUrl(), info.fileName(),
                    info.hashes(), info.sizeBytes(), info.restartRequired(), info.releasePageUrl(),
                    info.publishedEpochMs());
        } catch (Exception e) {
            ctx.logger().fine("Changelog fetch failed: " + e.getMessage());
            return info;
        }
    }

    // ==== Download & stage ====

    /**
     * Download the pending update, verify it, back up the running jar and
     * stage the new one for install on the next restart. Reports progress to
     * {@code sender}. Requires a prior check to have found an update.
     */
    public void downloadAndStage(S sender) {
        // An explicit, admin-initiated download is allowed from NOTIFY up: notify
        // mode offers a "download in the background" button, and clicking it is a
        // clear opt-in. Only silent CHECK_ONLY (and off) refuse.
        if (!mode.atLeast(UpdateMode.NOTIFY)) {
            sendFormatted(sender, "engine.downloads-disabled",
                    "{plugin}: downloads are disabled (mode {mode}).",
                    Map.of("plugin", pluginName, "mode", String.valueOf(mode)), Map.of());
            return;
        }
        // An admin who types the download command outrides the settle-in wait,
        // they asked for this version by hand, so give it to them.
        UpdateInfo info = pendingUpdate != null ? pendingUpdate : heldUpdate;
        if (info == null) {
            sendFormatted(sender, "engine.no-update-found",
                    "{plugin}: no update has been found yet. Run a check first.",
                    Map.of("plugin", pluginName), Map.of());
            return;
        }
        if (info.version().equalsIgnoreCase(stagedVersion)) {
            String locale = senderLocale(sender);
            boolean rich = useRichFormatting();
            sendFormatted(sender, "engine.already-downloaded",
                    "{plugin}: {version} is already downloaded. To finish, {hint}.",
                    Map.of("plugin", pluginName, "version", info.version()),
                    Map.of("hint", applyHint(locale, rich)));
            return;
        }
        if (staging.get()) {
            sendFormatted(sender, "engine.download-in-progress",
                    "{plugin}: a download is already in progress.",
                    Map.of("plugin", pluginName), Map.of());
            return;
        }
        sendFormatted(sender, "engine.downloading",
                "{plugin}: downloading {version} in the background...",
                Map.of("plugin", pluginName, "version", info.version()), Map.of());
        runAsync(() -> guarded(() -> {
            StageOutcome outcome = stage(info);
            runGlobal(() -> {
                String locale = senderLocale(sender);
                boolean rich = useRichFormatting();
                switch (outcome.status()) {
                    case ALREADY_IN_PROGRESS -> sendFormatted(sender, "engine.download-in-progress",
                            "{plugin}: a download is already in progress.",
                            Map.of("plugin", pluginName), Map.of());
                    case DOWNLOADED -> sendFormatted(sender, "engine.downloaded",
                            "{plugin}: downloaded {version}. To finish, {hint}.",
                            Map.of("plugin", pluginName, "version", info.version()),
                            Map.of("hint", applyHint(locale, rich)));
                    case FAILED -> sendFormatted(sender, "engine.download-failed",
                            "{plugin}: update failed: {error}",
                            Map.of("plugin", pluginName),
                            Map.of("error", formattedErrorMessage(outcome.errorMessage(), locale, rich, false)));
                }
                // Follow-up "ready to install" notice to every admin (not just the
                // clicker), telling them whether it hot-reloads or needs a restart.
                if (info.version().equalsIgnoreCase(stagedVersion)) announceStaged(info);
            });
        }));
    }

    /** Whether the staged update can be applied right now without a restart. */
    public boolean canHotReloadNow() {
        return hasReloadEngine() && reloadRefusal() == null;
    }

    private String effectiveApplyCommand() {
        if (applyCommand != null && !applyCommand.isBlank()) {
            return applyCommand;
        }
        return commandRoot != null ? commandRoot + " update apply" : null;
    }

    private String applyHint() {
        String cmd = effectiveApplyCommand();
        return canHotReloadNow()
                ? "apply it now with " + (cmd != null ? cmd : "the apply command")
                : restartPhrase() + " to apply it";
    }

    private String applyHint(String locale, boolean rich) {
        if (messages == null) return applyHint();
        if (canHotReloadNow()) {
            String cmd = effectiveApplyCommand();
            if (cmd != null) {
                return formatEngineText("engine.apply-hint-reload-cmd",
                        "apply it now with {command}",
                        locale, rich, Map.of("command", cmd), Map.of());
            }
            return formatEngineText("engine.apply-hint-reload",
                    "apply it now with the apply command",
                    locale, rich, Map.of(), Map.of());
        }
        return formatEngineText("engine.apply-hint-restart",
                restartPhrase() + " to apply it",
                locale, rich, Map.of(), Map.of());
    }

    private void announceStaged(UpdateInfo info) {
        boolean canReload = canHotReloadNow();
        noticeStagedConsole(info, canReload);
        forEachAdmin(admin -> noticeStaged(admin, info, canReload));
    }

    private String stageConsoleMessage(UpdateInfo info, StageOutcome outcome) {
        return switch (outcome.status()) {
            case ALREADY_IN_PROGRESS -> "a download is already in progress.";
            case DOWNLOADED -> "downloaded " + info.version() + ". To finish, " + applyHint() + ".";
            case FAILED -> "update failed: " + outcome.errorMessage();
        };
    }

    /** Stage the given update. Returns a structured outcome for console or player formatting. */
    private StageOutcome stage(UpdateInfo info) {
        if (!staging.compareAndSet(false, true)) {
            return new StageOutcome(StageStatus.ALREADY_IN_PROGRESS, null);
        }
        try {
            DownloadPipeline.StagingResult result =
                    buildPipeline().downloadAndStage(info, downloadHeaders, currentJar(), currentVersion);
            pendingStore.save(new PendingUpdateStore.Pending(
                    info.version(), result.backupFile().toString(), 0, PendingUpdateStore.currentBootId()));
            stagedVersion = info.version();
            logger().info("Staged update " + info.version() + " -> " + result.stagedFile());
            return new StageOutcome(StageStatus.DOWNLOADED, null);
        } catch (Exception e) {
            logger().log(Level.WARNING, "Update staging failed", e);
            return new StageOutcome(StageStatus.FAILED, e.getMessage());
        } finally {
            staging.set(false);
        }
    }

    /**
     * Stage the most recent backup jar for install on the next restart,
     * the supported one-command recovery path after a bad update.
     */
    public void restoreBackup(S sender) {
        if (stopped) return;
        runAsync(() -> guarded(() -> {
            Path latest = null;
            Exception error = null;
            try {
                latest = buildBackupManager().latestBackup();
                if (latest != null) {
                    buildPipeline().stageLocal(latest, currentJar());
                    pendingStore.clear();
                    stagedVersion = null;
                }
            } catch (Exception e) {
                logger().log(Level.WARNING, "Backup restore failed", e);
                error = e;
            }
            Path finalLatest = latest;
            Exception finalError = error;
            runGlobal(() -> {
                if (finalError != null) {
                    sendFormatted(sender, "engine.restore-failed",
                            "{plugin}: restore failed: {error}",
                            Map.of("plugin", pluginName),
                            Map.of("error", formattedError(finalError, senderLocale(sender), useRichFormatting(), false)));
                } else if (finalLatest == null) {
                    sendFormatted(sender, "engine.restore-no-backups",
                            "{plugin}: no backups found.",
                            Map.of("plugin", pluginName), Map.of());
                } else {
                    sendFormatted(sender, "engine.restore-ready",
                            "{plugin}: the previous version ({file}) is ready. " + capitalize(restartPhrase()) + " to go back to it.",
                            Map.of("plugin", pluginName, "file", finalLatest.getFileName().toString()), Map.of());
                }
            });
        }));
    }

    /**
     * Apply a staged update immediately via the platform's reload engine, with
     * no restart. Refused when there is none, nothing is staged, or its safety
     * checks fail. On success the running plugin instance is replaced.
     */
    public void applyNow(S sender) {
        applyNow(sender, false);
    }

    private void applyNow(S sender, boolean englishOnly) {
        if (stopped) return;
        if (!hasReloadEngine()) {
            sendEngineMessage(sender, englishOnly, "engine.apply-unavailable",
                    "{plugin}: installing without a restart isn't available here. "
                            + capitalize(restartPhrase()) + " to apply the update.",
                    Map.of("plugin", pluginName), Map.of());
            return;
        }
        String staged = stagedVersion;
        if (staged == null) {
            sendEngineMessage(sender, englishOnly, "engine.apply-nothing-staged",
                    "{plugin}: nothing has been downloaded yet. Run the download command first.",
                    Map.of("plugin", pluginName), Map.of());
            return;
        }
        String refusal = reloadRefusal();
        if (refusal != null) {
            sendEngineMessage(sender, englishOnly, "engine.apply-refused",
                    "{plugin}: hot reload refused: {reason} "
                            + capitalize(restartPhrase()) + " to apply the staged update.",
                    Map.of("plugin", pluginName, "reason", refusal), Map.of());
            return;
        }
        if (!applying.compareAndSet(false, true)) {
            sendEngineMessage(sender, englishOnly, "engine.apply-in-progress",
                    "{plugin}: a hot reload is already in progress.",
                    Map.of("plugin", pluginName), Map.of());
            return;
        }
        runGlobal(() -> {
            try {
                Path stagedJar = stagedJar();
                if (!Files.exists(stagedJar)) {
                    stagedVersion = null;
                    pendingStore.clear();
                    sendEngineMessage(sender, englishOnly, "engine.apply-missing",
                            "{plugin}: the downloaded update is missing. Run the download command again.",
                            Map.of("plugin", pluginName), Map.of());
                    return;
                }
                PendingUpdateStore.Pending pending = pendingStore.load();
                Path backup = pending != null && pending.backupPath() != null
                        ? Path.of(pending.backupPath()) : null;
                sendEngineMessage(sender, englishOnly, "engine.apply-starting",
                        "{plugin}: hot-reloading to {version}: watch the console for the outcome.",
                        Map.of("plugin", pluginName, "version", staged), Map.of());
                logger().warning("Hot reload starting: " + currentVersion + " -> " + staged);
                // The marker is reconciled by the NEW instance's start().
                reload(stagedJar, backup);
            } catch (Exception e) {
                logger().log(Level.SEVERE, "Hot reload failed", e);
                sendEngineMessage(sender, englishOnly, "engine.apply-failed",
                        "{plugin}: hot reload failed: {error}. A restart may be needed.",
                        Map.of("plugin", pluginName),
                        Map.of("error", formattedError(e, senderLocale(sender), useRichFormatting(), englishOnly)));
            } finally {
                applying.set(false);
            }
        });
    }

    /** The staged jar for the live one, whether or not it exists yet. */
    public Path stagedJar() {
        return stagingFolder().resolve(currentJar().getFileName().toString());
    }

    private DownloadPipeline buildPipeline() {
        return new DownloadPipeline(http, stateDir.resolve("tmp"), stagingFolder(),
                buildBackupManager(), requireHash, logger());
    }

    private BackupManager buildBackupManager() {
        return new BackupManager(stateDir.resolve("backups"), backupRetention, logger());
    }

    // ==== Accessors ====

    public String pluginName() {
        return pluginName;
    }

    /** The update found by the most recent check, or null when up to date/ignored. */
    public UpdateInfo pendingUpdate() {
        return pendingUpdate;
    }

    public UpdateCheckResult lastResult() {
        return lastResult;
    }

    /**
     * A newer version that was found but is still inside its settle-in window,
     * or null. Nothing is announced, downloaded or staged for it until the
     * wait is over.
     */
    public UpdateInfo heldUpdate() {
        return heldUpdate;
    }

    /** Plain-English explanation of the settle-in wait, or null when nothing is held back. */
    public String holdNotice() {
        UpdateInfo held = heldUpdate;
        if (held == null) return null;
        long remainingMs = heldUntilEpochMs - System.currentTimeMillis();
        long hours = Math.max(1L, Math.round(remainingMs / 3_600_000.0));
        return "version " + held.version() + " is out (you have " + currentVersion + "), but it is brand new."
                + " It will be offered in about " + hours + " hour(s). New releases have to be available for "
                + minimumReleaseAge.toHours() + " hour(s) first, so a quick fix-up release can land before"
                + " this server takes one. Use the download command to install it right away anyway.";
    }

    /** Localized explanation of the settle-in wait for {@code sender}, or null when nothing is held back. */
    public String holdNoticeFor(S sender) {
        return holdNotice(senderLocale(sender), useRichFormatting());
    }

    protected String holdNotice(String locale, boolean rich) {
        if (messages == null) return holdNotice();
        UpdateInfo held = heldUpdate;
        if (held == null) return null;
        long remainingMs = heldUntilEpochMs - System.currentTimeMillis();
        long hours = Math.max(1L, Math.round(remainingMs / 3_600_000.0));
        String fallback = "version {latest} is out (you have {current}), but it is brand new."
                + " It will be offered in about {hours} hour(s). New releases have to be available for "
                + "{min_hours} hour(s) first, so a quick fix-up release can land before"
                + " this server takes one. Use the download command to install it right away anyway.";
        return formatEngineText("engine.hold-notice", fallback, locale, rich,
                Map.of(
                        "latest", held.version(),
                        "current", currentVersion,
                        "hours", String.valueOf(hours),
                        "min_hours", String.valueOf(minimumReleaseAge.toHours())),
                Map.of());
    }

    public String currentVersion() {
        return currentVersion;
    }

    /** The version currently downloaded and waiting to be installed, or null. */
    public String stagedVersion() {
        return stagedVersion;
    }

    /** One plain-English line on where things stand, for status commands. */
    public String statusLine() {
        String staged = stagedVersion;
        if (staged != null) {
            return "update " + staged + " is downloaded and ready (" + applyHint() + ").";
        }
        UpdateInfo pending = pendingUpdate;
        if (pending != null) {
            return "update available: " + pending.version() + " (you have " + currentVersion + ").";
        }
        String held = holdNotice();
        if (held != null) return "waiting: " + held;
        UpdateCheckResult last = lastResult;
        if (last == null) {
            return "no update check has run yet (you have " + currentVersion + "). Run the check command to check now.";
        }
        return switch (last.status()) {
            case FAILED -> "the last update check failed"
                    + (last.error() != null ? " (" + last.error().getMessage() + ")" : "")
                    + ". You have " + currentVersion + ".";
            case IGNORED -> "the latest version, " + last.info().version() + ", is on your ignore list. You have "
                    + currentVersion + ".";
            default -> "up to date (" + currentVersion + ") as of the last check.";
        };
    }

    /** Localized status line for {@code sender}. */
    public String statusLineFor(S sender) {
        return statusLine(senderLocale(sender), useRichFormatting());
    }

    protected String statusLine(String locale, boolean rich) {
        if (messages == null) return statusLine();
        String staged = stagedVersion;
        if (staged != null) {
            return formatEngineText("engine.status-staged",
                    "update {version} is downloaded and ready ({hint}).",
                    locale, rich,
                    Map.of("version", staged),
                    Map.of("hint", applyHint(locale, rich)));
        }
        UpdateInfo pending = pendingUpdate;
        if (pending != null) {
            return formatEngineText("engine.status-available",
                    "update available: {latest} (you have {current}).",
                    locale, rich,
                    Map.of("latest", pending.version(), "current", currentVersion),
                    Map.of());
        }
        String held = holdNotice(locale, rich);
        if (held != null) {
            return formatEngineText("engine.status-waiting",
                    "waiting: {notice}",
                    locale, rich,
                    Map.of(),
                    Map.of("notice", held));
        }
        UpdateCheckResult last = lastResult;
        if (last == null) {
            return formatEngineText("engine.status-not-checked",
                    "no update check has run yet (you have {current}). Run the check command to check now.",
                    locale, rich,
                    Map.of("current", currentVersion),
                    Map.of());
        }
        return switch (last.status()) {
            case FAILED -> {
                if (last.error() != null && last.error().getMessage() != null && !last.error().getMessage().isBlank()) {
                    yield formatEngineText("engine.status-failed",
                            "the last update check failed ({error}). You have {current}.",
                            locale, rich,
                            Map.of("current", currentVersion, "error", last.error().getMessage()),
                            Map.of());
                }
                yield formatEngineText("engine.status-failed-no-error",
                        "the last update check failed. You have {current}.",
                        locale, rich,
                        Map.of("current", currentVersion),
                        Map.of());
            }
            case IGNORED -> formatEngineText("engine.status-ignored",
                    "the latest version, {latest}, is on your ignore list. You have {current}.",
                    locale, rich,
                    Map.of("latest", last.info().version(), "current", currentVersion),
                    Map.of());
            default -> formatEngineText("engine.status-up-to-date",
                    "up to date ({current}) as of the last check.",
                    locale, rich,
                    Map.of("current", currentVersion),
                    Map.of());
        };
    }

    public String permission() {
        return permission;
    }

    public String commandRoot() {
        return commandRoot;
    }

    public UpdateMode mode() {
        return mode;
    }

    /** Tab-completion suggestions for the update subcommand tail. */
    public List<String> tabComplete(String[] args) {
        if (args.length == 0) return ACTIONS;
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> matches = new ArrayList<>();
            for (String action : ACTIONS) {
                if (action.startsWith(prefix)) matches.add(action);
            }
            return matches;
        }
        if (args.length == 2 && "ignore".equalsIgnoreCase(args[0])) {
            UpdateInfo info = pendingUpdate != null ? pendingUpdate : heldUpdate;
            if (info != null && info.version().toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT))) {
                return List.of(info.version());
            }
        }
        return List.of();
    }

    /** Suppress notifications for a version until a newer one is released. */
    public void ignoreVersion(String version) {
        state.ignore(version);
        UpdateInfo pending = pendingUpdate;
        if (pending != null && pending.version().equalsIgnoreCase(version)) {
            pendingUpdate = null;
        }
        UpdateInfo held = heldUpdate;
        if (held != null && held.version().equalsIgnoreCase(version)) {
            heldUpdate = null;
        }
        UpdateCheckResult last = lastResult;
        if (last != null && last.info() != null && last.info().version().equalsIgnoreCase(version)) {
            lastResult = UpdateCheckResult.ignored(last.info());
        }
    }

    public void unignoreVersion(String version) {
        state.unignore(version);
        UpdateCheckResult last = lastResult;
        if (last != null && last.status() == UpdateCheckResult.Status.IGNORED
                && last.info() != null && last.info().version().equalsIgnoreCase(version)) {
            handleResult(evaluate(last.info()), false, null);
        }
    }
}
