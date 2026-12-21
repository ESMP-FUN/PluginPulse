package io.github.darkstarworks.ppcompanion.setup;

import io.github.darkstarworks.pluginpulse.platform.SchedulerAdapter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * A gentle hint toward the tour when an admin joins: at most weekly and {@link #MAX_REMINDERS}
 * times, never again once the tour is opened, plus one follow-up a week after a Stop.
 * Switched off with setup-reminder in config.yml.
 */
public final class SetupReminderService implements Listener {

    public static final String PERMISSION = "pluginpulse.setup";
    public static final int MAX_REMINDERS = 3;
    public static final long WEEK_MS = 7L * 24 * 60 * 60 * 1000;

    private final JavaPlugin plugin;
    private final SetupState state;
    private final SetupTexts texts;
    private final SchedulerAdapter scheduler;

    public SetupReminderService(JavaPlugin plugin, SetupState state, SetupTexts texts, SchedulerAdapter scheduler) {
        this.plugin = plugin;
        this.state = state;
        this.texts = texts;
        this.scheduler = scheduler;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!plugin.getConfig().getBoolean("setup-reminder", true)) return;
        if (state.completed()) return;
        Player player = event.getPlayer();
        if (!player.hasPermission(PERMISSION)) return;
        long now = System.currentTimeMillis();

        synchronized (state) {
            if (state.touched()) {
                if (state.followUpEpoch() != 0L && !state.followUpShown() && now >= state.followUpEpoch()) {
                    state.followUpShown(true);
                    later(player, () -> texts.send(player, "setup.reminder-resume"));
                }
                return;
            }
            if (state.reminderCount() >= MAX_REMINDERS) return;
            if (now - state.lastReminderEpoch() < WEEK_MS) return;
            state.reminderCount(state.reminderCount() + 1);
            state.lastReminderEpoch(now);
        }
        later(player, () -> texts.send(player, "setup.reminder"));
    }

    /** Two seconds later, once the join messages have gone by. */
    private void later(Player player, Runnable action) {
        Delay.run(scheduler, 40L, () -> scheduler.runAtEntity(player, () -> {
            if (player.isOnline()) action.run();
        }));
    }
}
