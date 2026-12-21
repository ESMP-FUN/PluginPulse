package io.github.darkstarworks.ppcompanion.setup;

import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The engine behind the tour, shared by the Dialog and chat renderers: each admin's position,
 * and applying a change to config.yml. {@code onChange} puts the new values to work.
 */
public final class SetupController {

    private final JavaPlugin plugin;
    private final SetupState state;
    private final Consumer<String> onChange;
    // In memory; saved only on Pause.
    private final Map<UUID, Integer> progress = new ConcurrentHashMap<>();

    public SetupController(JavaPlugin plugin, SetupState state, Runnable onChange) {
        this(plugin, state, ignored -> onChange.run());
    }

    public SetupController(JavaPlugin plugin, SetupState state, Consumer<String> onChange) {
        this.plugin = plugin;
        this.state = state;
        this.onChange = onChange;
    }

    public SetupState state() {
        return state;
    }

    public int stepCount() {
        return SetupCatalog.count();
    }

    public SetupStep stepAt(int index) {
        return SetupCatalog.stepAt(index);
    }

    public int currentIndex(UUID uuid) {
        return progress.getOrDefault(uuid, 0);
    }

    public void jumpTo(UUID uuid, int index) {
        progress.put(uuid, clamp(index));
    }

    /** Begin (or restart) at the first step; ends the first-time reminders. */
    public void start(UUID uuid) {
        progress.put(uuid, 0);
        markTouched();
    }

    /** Resume from a saved pause; returns the step to show. */
    public int resume(UUID uuid) {
        Integer paused = state.pausedIndex(uuid);
        int idx = paused == null ? 0 : clamp(paused);
        progress.put(uuid, idx);
        state.clearPaused(uuid);
        markTouched();
        return idx;
    }

    public boolean hasPaused(UUID uuid) {
        return state.pausedIndex(uuid) != null;
    }

    /** The next step, or -1 when the tour is done. */
    public int advance(UUID uuid) {
        int next = currentIndex(uuid) + 1;
        if (next >= stepCount()) {
            progress.remove(uuid);
            markComplete();
            return -1;
        }
        progress.put(uuid, next);
        return next;
    }

    public int back(UUID uuid) {
        int prev = Math.max(0, currentIndex(uuid) - 1);
        progress.put(uuid, prev);
        return prev;
    }

    public void pause(UUID uuid) {
        state.setPaused(uuid, currentIndex(uuid));
        progress.remove(uuid);
    }

    public void stop(UUID uuid) {
        progress.remove(uuid);
        state.clearPaused(uuid);
        // Stopped early after the first reminders were used up: one gentle nudge a week from now.
        if (!state.completed()
                && state.reminderCount() >= SetupReminderService.MAX_REMINDERS
                && state.followUpEpoch() == 0L) {
            state.followUpEpoch(System.currentTimeMillis() + SetupReminderService.WEEK_MS);
        }
    }

    public void markComplete() {
        state.completed(true);
    }

    /**
     * Changes the one line of config.yml that holds {@code path} and leaves the rest of the file
     * as it is. saveConfig would drop the empty "plugins:" list and the comments above it.
     */
    public synchronized void apply(String path, Object value) {
        plugin.getConfig().set(path, value);
        Path file = plugin.getDataFolder().toPath().resolve("config.yml");
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            List<String> lines = Files.exists(file)
                    ? new ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8)) : new ArrayList<>();
            List<String> updated = withValue(lines, path, value);
            Path tmp = Files.createTempFile(file.toAbsolutePath().getParent(), "config-", ".tmp");
            try {
                Files.write(tmp, updated, StandardCharsets.UTF_8);
                try {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException atomicFailed) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save " + path + " to config.yml: " + e.getMessage());
        }
        onChange.accept(path);
    }

    /** {@code lines} with the top-level {@code key} set to {@code value}, added at the end when missing. */
    static List<String> withValue(List<String> lines, String key, Object value) {
        String line = key + ": " + value;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (l.startsWith(key + ":")) {
                lines.set(i, line);
                return lines;
            }
        }
        if (!lines.isEmpty() && !lines.get(lines.size() - 1).isBlank()) lines.add("");
        lines.add(line);
        return lines;
    }

    public boolean isEnabled(String path, boolean def) {
        return plugin.getConfig().getBoolean(path, def);
    }

    public Object currentValue(String path) {
        return plugin.getConfig().get(path);
    }

    /** The label of the answer that matches the current value, or the raw value. */
    public String currentLabel(SetupStep.Choice step, SetupTexts texts, CommandSender sender) {
        Object value = currentValue(step.configPath());
        if ("language".equals(step.configPath())) {
            return texts.displayLanguage(sender, value);
        }
        if (value == null) {
            String notSet = texts.template(sender, "setup.ui.not-set");
            return notSet != null ? notSet : "not set";
        }
        for (SetupStep.ChoiceOption opt : step.options()) {
            if (opt.value().toString().equalsIgnoreCase(value.toString())) {
                String label = texts.template(sender, opt.labelKey());
                return label != null ? label : opt.optionId();
            }
        }
        return value.toString();
    }

    private void markTouched() {
        if (!state.touched()) state.touched(true);
    }

    private int clamp(int index) {
        return Math.max(0, Math.min(stepCount() - 1, index));
    }
}
