package io.github.darkstarworks.pluginpulse.state;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Marker written when an update is staged into the server update folder,
 * cleared when the new version successfully boots. If the marker survives
 * several boots, the staged update never applied (or keeps failing) and
 * automatic re-staging should stop.
 */
public final class PendingUpdateStore {

    public record Pending(String stagedVersion, String backupPath, int attempts, long bootId) {
        public Pending(String stagedVersion, String backupPath, int attempts) {
            this(stagedVersion, backupPath, attempts, 0L);
        }
    }

    /** Identifier for the current JVM process, so reloads don't look like failed restarts. */
    public static long currentBootId() {
        return ProcessHandle.current().info().startInstant()
                .map(Instant::toEpochMilli)
                .orElseGet(() -> ProcessHandle.current().pid());
    }

    private static final Gson GSON = new Gson();

    private final Path file;
    private final Logger logger;

    public PendingUpdateStore(Path file, Logger logger) {
        this.file = file;
        this.logger = logger;
    }

    public synchronized Pending load() {
        if (!Files.exists(file)) return null;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            return new Pending(
                    root.get("stagedVersion").getAsString(),
                    root.has("backupPath") && !root.get("backupPath").isJsonNull()
                            ? root.get("backupPath").getAsString() : null,
                    root.has("attempts") ? root.get("attempts").getAsInt() : 0,
                    root.has("bootId") && !root.get("bootId").isJsonNull()
                            ? root.get("bootId").getAsLong() : 0L);
        } catch (Exception e) {
            logger.log(Level.WARNING, "Could not read pending-update marker: " + e.getMessage());
            return null;
        }
    }

    public synchronized void save(Pending pending) {
        try {
            Files.createDirectories(file.getParent());
            JsonObject root = new JsonObject();
            root.addProperty("stagedVersion", pending.stagedVersion());
            root.addProperty("backupPath", pending.backupPath());
            root.addProperty("attempts", pending.attempts());
            root.addProperty("bootId", pending.bootId());
            Path tmp = Files.createTempFile(file.toAbsolutePath().getParent(), "pending-", ".tmp");
            try {
                Files.writeString(tmp, GSON.toJson(root));
                try {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException atomicFailed) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            logger.log(Level.WARNING, "Could not write pending-update marker: " + e.getMessage());
        }
    }

    public synchronized void clear() {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            logger.log(Level.WARNING, "Could not delete pending-update marker: " + e.getMessage());
        }
    }
}
