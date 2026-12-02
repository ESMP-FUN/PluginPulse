package io.github.darkstarworks.ppcompanion.setup;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.UUID;

/**
 * Saved tour progress in setup-state.yml (not config.yml, so no comments to keep): whether the
 * tour was opened or finished, the reminder counters, and each admin's paused step.
 */
public final class SetupState {

    public static final String FILE_NAME = "setup-state.yml";

    private final File dataFolder;
    private final File file;
    private final YamlConfiguration cfg = new YamlConfiguration();

    public SetupState(File dataFolder) {
        this.dataFolder = dataFolder;
        this.file = new File(dataFolder, FILE_NAME);
        if (file.exists()) {
            try {
                cfg.load(file);
            } catch (IOException | InvalidConfigurationException ignored) {
                // a broken state file only means the reminders start over
            }
        }
    }

    /** Once true (the tour was opened), the first-time reminders stop for good. */
    public boolean touched() {
        return cfg.getBoolean("touched", false);
    }

    public void touched(boolean v) {
        set("touched", v);
    }

    public boolean completed() {
        return cfg.getBoolean("completed", false);
    }

    public void completed(boolean v) {
        set("completed", v);
    }

    public int reminderCount() {
        return cfg.getInt("reminder.count", 0);
    }

    public void reminderCount(int v) {
        set("reminder.count", v);
    }

    public long lastReminderEpoch() {
        return cfg.getLong("reminder.last-epoch", 0L);
    }

    public void lastReminderEpoch(long v) {
        set("reminder.last-epoch", v);
    }

    /** When set (epoch ms), one "you started but didn't finish" nudge is due after it. 0 = none. */
    public long followUpEpoch() {
        return cfg.getLong("follow-up-epoch", 0L);
    }

    public void followUpEpoch(long v) {
        set("follow-up-epoch", v);
    }

    public boolean followUpShown() {
        return cfg.getBoolean("follow-up-shown", false);
    }

    public void followUpShown(boolean v) {
        set("follow-up-shown", v);
    }

    public Integer pausedIndex(UUID uuid) {
        String key = "paused." + uuid;
        return cfg.contains(key) ? cfg.getInt(key) : null;
    }

    public void setPaused(UUID uuid, int index) {
        set("paused." + uuid, index);
    }

    public void clearPaused(UUID uuid) {
        set("paused." + uuid, null);
    }

    private synchronized void set(String path, Object value) {
        cfg.set(path, value);
        try {
            if (!dataFolder.exists()) dataFolder.mkdirs();
            cfg.save(file);
        } catch (IOException ignored) {
            // progress is a convenience; losing it is harmless
        }
    }
}
