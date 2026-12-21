package io.github.darkstarworks.pluginpulse.state;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.darkstarworks.pluginpulse.UpdateInfo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Persisted updater state: versions the admin chose to ignore, plus the last
 * check timestamp, last-known latest version and the release that check found.
 * The remembered release lets a restart or reload reuse a recent answer instead
 * of asking the source again (GitHub allows 60 anonymous requests an hour).
 *
 * <p>Stored at {@code <dataFolder>/pluginpulse/state.json}.</p>
 */
public final class IgnoreStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private final Logger logger;

    private final Set<String> ignoredVersions = new HashSet<>();
    private long lastCheckEpochMs;
    private String lastKnownLatest;
    private long firstSeenEpochMs;
    private String cachedKey;
    private int cachedSource = -1;
    private JsonObject cachedInfo;

    public IgnoreStore(Path file, Logger logger) {
        this.file = file;
        this.logger = logger;
        load();
    }

    private synchronized void load() {
        if (!Files.exists(file)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            if (root.has("ignoredVersions")) {
                root.getAsJsonArray("ignoredVersions")
                        .forEach(el -> ignoredVersions.add(el.getAsString().toLowerCase(Locale.ROOT)));
            }
            if (root.has("lastCheckEpochMs")) lastCheckEpochMs = root.get("lastCheckEpochMs").getAsLong();
            if (root.has("lastKnownLatest") && !root.get("lastKnownLatest").isJsonNull()) {
                lastKnownLatest = root.get("lastKnownLatest").getAsString();
            }
            if (root.has("firstSeenEpochMs")) firstSeenEpochMs = root.get("firstSeenEpochMs").getAsLong();
            if (root.has("cachedKey") && root.has("cachedInfo") && root.get("cachedInfo").isJsonObject()) {
                cachedKey = root.get("cachedKey").getAsString();
                cachedSource = root.has("cachedSource") ? root.get("cachedSource").getAsInt() : -1;
                cachedInfo = root.getAsJsonObject("cachedInfo");
            }
        } catch (Exception e) {
            logger.log(Level.WARNING, "Could not read updater state " + file + ": " + e.getMessage());
        }
    }

    public synchronized void save() {
        try {
            Files.createDirectories(file.getParent());
            JsonObject root = new JsonObject();
            var arr = new com.google.gson.JsonArray();
            ignoredVersions.forEach(arr::add);
            root.add("ignoredVersions", arr);
            root.addProperty("lastCheckEpochMs", lastCheckEpochMs);
            root.addProperty("lastKnownLatest", lastKnownLatest);
            root.addProperty("firstSeenEpochMs", firstSeenEpochMs);
            if (cachedKey != null && cachedInfo != null) {
                root.addProperty("cachedKey", cachedKey);
                root.addProperty("cachedSource", cachedSource);
                root.add("cachedInfo", cachedInfo);
            }
            writeAtomic(file, GSON.toJson(root));
        } catch (IOException e) {
            logger.log(Level.WARNING, "Could not write updater state " + file + ": " + e.getMessage());
        }
    }

    private static void writeAtomic(Path file, String content) throws IOException {
        Path tmp = Files.createTempFile(file.toAbsolutePath().getParent(), "state-", ".tmp");
        try {
            Files.writeString(tmp, content);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailed) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    public synchronized boolean isIgnored(String version) {
        return ignoredVersions.contains(version.toLowerCase(Locale.ROOT));
    }

    public synchronized void ignore(String version) {
        ignoredVersions.add(version.toLowerCase(Locale.ROOT));
        save();
    }

    public synchronized void unignore(String version) {
        ignoredVersions.remove(version.toLowerCase(Locale.ROOT));
        save();
    }

    public synchronized long lastCheckEpochMs() {
        return lastCheckEpochMs;
    }

    public synchronized String lastKnownLatest() {
        return lastKnownLatest;
    }

    /**
     * When {@link #lastKnownLatest()} was first seen by this server, or 0 when
     * unknown. Stands in for the publisher's release time when a source doesn't
     * publish one, so the "let a release settle first" hold still has a clock.
     */
    public synchronized long firstSeenEpochMs() {
        return firstSeenEpochMs;
    }

    public synchronized void recordCheck(String latestVersion) {
        this.lastCheckEpochMs = System.currentTimeMillis();
        if (latestVersion != null && !latestVersion.equalsIgnoreCase(lastKnownLatest)) {
            this.firstSeenEpochMs = this.lastCheckEpochMs;
        }
        this.lastKnownLatest = latestVersion;
        save();
    }

    /** Record a successful check and remember what it found, under {@code key}. */
    public synchronized void recordCheck(String key, int sourceIndex, UpdateInfo info) {
        this.cachedKey = key;
        this.cachedSource = sourceIndex;
        this.cachedInfo = toJson(info);
        recordCheck(info.version());
    }

    /** What a check under the same {@code key} found less than {@code maxAgeMs} ago, or null. */
    public synchronized Cached cached(String key, long maxAgeMs) {
        if (cachedInfo == null || key == null || !key.equals(cachedKey) || cachedSource < 0) return null;
        long age = System.currentTimeMillis() - lastCheckEpochMs;
        if (age < 0 || age >= maxAgeMs) return null;
        try {
            return new Cached(cachedSource, fromJson(cachedInfo), lastCheckEpochMs);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** A remembered check: which source answered, what it said, and when. */
    public record Cached(int sourceIndex, UpdateInfo info, long checkedEpochMs) {
    }

    private static JsonObject toJson(UpdateInfo info) {
        JsonObject o = new JsonObject();
        o.addProperty("version", info.version());
        o.addProperty("changelog", info.changelog());
        o.addProperty("downloadUrl", info.downloadUrl());
        o.addProperty("fileName", info.fileName());
        JsonObject hashes = new JsonObject();
        info.hashes().forEach(hashes::addProperty);
        o.add("hashes", hashes);
        o.addProperty("sizeBytes", info.sizeBytes());
        o.addProperty("restartRequired", info.restartRequired());
        o.addProperty("releasePageUrl", info.releasePageUrl());
        o.addProperty("publishedEpochMs", info.publishedEpochMs());
        return o;
    }

    private static UpdateInfo fromJson(JsonObject o) {
        Map<String, String> hashes = new HashMap<>();
        if (o.has("hashes") && o.get("hashes").isJsonObject()) {
            o.getAsJsonObject("hashes").entrySet().forEach(e -> hashes.put(e.getKey(), e.getValue().getAsString()));
        }
        return new UpdateInfo(o.get("version").getAsString(), text(o, "changelog"), text(o, "downloadUrl"),
                text(o, "fileName"), hashes, o.get("sizeBytes").getAsLong(), o.get("restartRequired").getAsBoolean(),
                text(o, "releasePageUrl"), o.get("publishedEpochMs").getAsLong());
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : null;
    }
}
