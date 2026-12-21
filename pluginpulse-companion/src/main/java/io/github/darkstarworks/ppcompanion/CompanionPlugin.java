package io.github.darkstarworks.ppcompanion;

import io.github.darkstarworks.pluginpulse.UpdateInfo;
import io.github.darkstarworks.pluginpulse.UpdateMode;
import io.github.darkstarworks.pluginpulse.UpdateSubcommand;
import io.github.darkstarworks.pluginpulse.Updater;
import io.github.darkstarworks.pluginpulse.engine.SourceConfig;
import io.github.darkstarworks.pluginpulse.platform.SchedulerAdapter;
import io.github.darkstarworks.pluginpulse.source.HttpSupport;
import io.github.darkstarworks.pluginpulse.source.UpdateSource;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import io.github.darkstarworks.ppcompanion.setup.Delay;
import io.github.darkstarworks.ppcompanion.setup.SetupCommand;
import io.github.darkstarworks.ppcompanion.setup.SetupController;
import io.github.darkstarworks.ppcompanion.setup.SetupReminderService;
import io.github.darkstarworks.ppcompanion.setup.SetupState;
import io.github.darkstarworks.ppcompanion.setup.SetupTexts;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A drop-in updater plugin for server owners. Reads {@code config.yml}, and for
 * each configured &amp; installed target plugin drives a {@link Updater} on its
 * behalf: no changes to the target plugin, no code.
 *
 * <p>Everything is done through the public builder API: the companion never
 * touches a target's internals, only its jar (via PluginPulse's normal
 * update-folder staging) and Bukkit's plugin manager.</p>
 */
public final class CompanionPlugin extends JavaPlugin implements Listener {

    private static final List<String> ACTIONS =
            List.of("list", "check", "download", "apply", "ignore", "unignore", "restore", "reload", "setup");

    /** Reason a configured plugin entry was skipped, localized when shown to a sender. */
    private record SkippedReason(String key, String fallback, Map<String, String> args) {
        static SkippedReason of(String key, String fallback) {
            return new SkippedReason(key, fallback, Map.of());
        }

        static SkippedReason of(String key, String fallback, Map<String, String> args) {
            return new SkippedReason(key, fallback, args);
        }
    }

    /** Immutable snapshots swapped on start/reload/stop so Folia and async reads never race. */
    private volatile Map<String, Updater> updaters = Map.of();
    private volatile Map<String, UpdateSubcommand> subcommands = Map.of();
    private volatile Map<String, SkippedReason> skipped = Map.of();
    /** The plugin instance each updater was built for; a hot reload replaces it. */
    private volatile Map<String, Plugin> targets = Map.of();

    private SchedulerAdapter scheduler;
    private HttpSupport.SharedClient sharedHttp;
    private CompanionMessages messages;
    private SetupCommand setupCommand;
    private SchedulerAdapter.TaskHandle pendingRestart;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        scheduler = SchedulerAdapter.create(this);
        sharedHttp = new HttpSupport.SharedClient();
        messages = new CompanionMessages();
        messages.reload(this);
        getLogger().info(ServerSupport.detect().startupLine());

        SetupState setupState = new SetupState(getDataFolder());
        SetupTexts setupTexts = new SetupTexts(messages.resolver());
        SetupController controller = new SetupController(this, setupState, changedPath -> {
            if ("language".equals(changedPath)) {
                messages.reload(this);
            }
            restartSoon();
        });
        setupCommand = new SetupCommand(this, controller, setupTexts, scheduler);
        getServer().getPluginManager().registerEvents(
                new SetupReminderService(this, setupState, setupTexts, scheduler), this);
        getServer().getPluginManager().registerEvents(this, this);

        // Each target's updater registers tasks and a listener in the target's
        // name, which the server refuses until that target is enabled. Plugins
        // enable in an order we don't control, so wait for the first tick, by
        // which time every plugin has had its turn.
        scheduler.runGlobal(this::startAll);
    }

    /**
     * A managed plugin that comes back as a new instance (a hot reload, or a plugin manager
     * reloading it) took its old updater's tasks with it, and that updater still reports the
     * old version. Build a fresh one for it once the reload has finished.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginEnable(PluginEnableEvent event) {
        Plugin enabled = event.getPlugin();
        for (Map.Entry<String, Plugin> entry : targets.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(enabled.getName()) && entry.getValue() != enabled) {
                String name = entry.getKey();
                scheduler.runGlobal(() -> restartTarget(name));
                return;
            }
        }
    }

    private synchronized void restartTarget(String name) {
        ConfigurationSection plugins = getConfig().getConfigurationSection("plugins");
        Object rawEntry = plugins != null ? plugins.getValues(false).get(name) : null;
        ConfigurationSection entry = rawEntry instanceof ConfigurationSection cs ? cs : null;
        Updater old = updaters.get(name);
        if (old != null) old.shutdown();
        Map<String, Updater> newUpdaters = new LinkedHashMap<>(updaters);
        Map<String, UpdateSubcommand> newSubcommands = new LinkedHashMap<>(subcommands);
        Map<String, SkippedReason> newSkipped = new LinkedHashMap<>(skipped);
        Map<String, Plugin> newTargets = new LinkedHashMap<>(targets);
        newUpdaters.remove(name);
        newSubcommands.remove(name);
        newSkipped.remove(name);
        newTargets.remove(name);
        if (entry == null) {
            newSkipped.put(name, SkippedReason.of("skipped.malformed", "malformed config entry"));
        } else {
            startTarget(name, entry, defaults(), newUpdaters, newSubcommands, newSkipped, newTargets);
        }
        this.updaters = Collections.unmodifiableMap(inConfigOrder(newUpdaters));
        this.subcommands = Collections.unmodifiableMap(inConfigOrder(newSubcommands));
        this.skipped = Collections.unmodifiableMap(inConfigOrder(newSkipped));
        this.targets = Collections.unmodifiableMap(inConfigOrder(newTargets));
    }

    /** The same entries in the order config.yml lists them, so /pluginpulse keeps its order. */
    private <V> Map<String, V> inConfigOrder(Map<String, V> map) {
        Map<String, V> ordered = new LinkedHashMap<>();
        ConfigurationSection plugins = getConfig().getConfigurationSection("plugins");
        if (plugins != null) {
            for (String key : plugins.getKeys(false)) {
                if (map.containsKey(key)) ordered.put(key, map.get(key));
            }
        }
        map.forEach(ordered::putIfAbsent);
        return ordered;
    }

    /** Put settings changed by the setup tour to work, a few seconds after the last change. */
    private synchronized void restartSoon() {
        if (pendingRestart != null) pendingRestart.cancel();
        pendingRestart = Delay.run(scheduler, 100L, () -> scheduler.runGlobal(() -> {
            synchronized (this) {
                pendingRestart = null;
                stopAll();
                startAll();
            }
        }));
    }

    private Defaults defaults() {
        return new Defaults(
                contact(getConfig().getString("user-agent-contact", "")),
                Math.max(1L, getConfig().getLong("check-interval-hours", 6L)),
                getConfig().getBoolean("hold-new-updates", false),
                Math.max(1L, getConfig().getLong("hold-new-updates-hours", 18L)),
                getConfig().getString("default-mode", "notify"),
                getConfig().getInt("backup-retention", 3));
    }

    private synchronized void startAll() {
        Map<String, Updater> newUpdaters = new LinkedHashMap<>();
        Map<String, UpdateSubcommand> newSubcommands = new LinkedHashMap<>();
        Map<String, SkippedReason> newSkipped = new LinkedHashMap<>();
        Map<String, Plugin> newTargets = new LinkedHashMap<>();

        ConfigurationSection plugins = getConfig().getConfigurationSection("plugins");
        if (plugins == null || plugins.getKeys(false).isEmpty()) {
            this.updaters = Map.of();
            this.subcommands = Map.of();
            this.skipped = Map.of();
            this.targets = Map.of();
            getLogger().info("No plugins configured yet: edit config.yml and run /pluginpulse reload.");
            return;
        }
        Defaults defaults = defaults();
        for (Map.Entry<String, Object> raw : plugins.getValues(false).entrySet()) {
            String name = raw.getKey();
            if (!(raw.getValue() instanceof ConfigurationSection entry)) {
                newSkipped.put(name, SkippedReason.of("skipped.malformed", "malformed config entry"));
                continue;
            }
            startTarget(name, entry, defaults, newUpdaters, newSubcommands, newSkipped, newTargets);
        }
        this.updaters = Collections.unmodifiableMap(newUpdaters);
        this.subcommands = Collections.unmodifiableMap(newSubcommands);
        this.skipped = Collections.unmodifiableMap(newSkipped);
        this.targets = Collections.unmodifiableMap(newTargets);
        getLogger().info("Managing " + newUpdaters.size() + " plugin(s); "
                + newSkipped.size() + " skipped.");
    }

    @Override
    public void onDisable() {
        synchronized (this) {
            if (pendingRestart != null) pendingRestart.cancel();
            pendingRestart = null;
        }
        stopAll();
        if (sharedHttp != null) {
            sharedHttp.close();
            sharedHttp = null;
        }
    }

    /** The top-level config values every entry starts from before its own overrides. */
    private record Defaults(String contact, long intervalHours, boolean holdNew, long holdHours,
                            String mode, int backupRetention) {
    }

    private void startTarget(String name, ConfigurationSection entry, Defaults defaults,
                             Map<String, Updater> newUpdaters,
                             Map<String, UpdateSubcommand> newSubcommands,
                             Map<String, SkippedReason> newSkipped,
                             Map<String, Plugin> newTargets) {
        Plugin target = findPlugin(name);
        if (target == null) {
            newSkipped.put(name, SkippedReason.of("skipped.not-installed", "not installed"));
            return;
        }
        if (!target.getName().equals(name)) {
            getLogger().info(name + ": matched installed plugin '" + target.getName() + "' (different capitalization).");
        }
        if (newTargets.values().stream().anyMatch(existing -> existing == target)) {
            newSkipped.put(name, SkippedReason.of("skipped.duplicate", "duplicate entry for {target}",
                    Map.of("target", target.getName())));
            return;
        }
        if (!target.isEnabled()) {
            newSkipped.put(name, SkippedReason.of("skipped.not-running",
                    "installed but not running (it failed to start or was turned off)"));
            return;
        }
        if (!(target instanceof JavaPlugin jp)) {
            newSkipped.put(name, SkippedReason.of("skipped.not-java-plugin",
                    "not a JavaPlugin (cannot be updated)"));
            return;
        }

        List<UpdateSource> sources = SourceConfig.sources(entry::get, SourceConfig.Platform.BUKKIT,
                getLogger(), name, "for this entry");
        if (sources.isEmpty()) {
            newSkipped.put(name, SkippedReason.of("skipped.no-source",
                    "no modrinth/github/hangar/builtbybit/jenkins source configured"));
            return;
        }

        String modeName = entry.getString("mode", defaults.mode());
        if (!SourceConfig.isKnownMode(modeName)) {
            getLogger().warning(name + ": unknown mode '" + modeName + "', using 'notify'.");
        }
        UpdateMode mode = parseMode(modeName);
        if (mode == null) {
            newSkipped.put(name, SkippedReason.of("skipped.mode-off", "mode: off"));
            return;
        }

        // Wait out a brand-new release before acting on it, unless this entry says
        // otherwise. Both keys fall back to the top-level values.
        boolean holdNew = entry.getBoolean("hold-new-updates", defaults.holdNew());
        long holdHours = Math.max(1L, entry.getLong("hold-new-updates-hours", defaults.holdHours()));

        try {
            String safeName = name.replaceAll("[^A-Za-z0-9._+\\-]", "");
            Updater.Builder builder = Updater.builder(jp)
                    .mode(mode)
                    .checkInterval(Duration.ofHours(defaults.intervalHours()))
                    .minimumReleaseAge(holdNew ? Duration.ofHours(holdHours) : Duration.ZERO)
                    // The companion owns the /pluginpulse command; don't have each
                    // target self-register one of its own.
                    .selfRegisterCommand(false)
                    // Notifications and command use are gated by OUR permission so
                    // one grant covers every managed plugin.
                    .permission("pluginpulse.admin")
                    .backupRetention(entry.getInt("backup-retention", defaults.backupRetention()))
                    .messages(messages.resolver());
            if (sharedHttp != null) {
                builder.sharedHttpClient(sharedHttp);
            }
            if (!safeName.isEmpty()) {
                builder.noticeCommands(
                        "/pluginpulse download " + safeName,
                        "/pluginpulse ignore " + safeName + " <latest>",
                        "/pluginpulse apply " + safeName);
            }
            String changelogUrl = trimToNull(entry.getString("changelog-url"));
            if (changelogUrl != null) builder.changelogUrl(changelogUrl);
            // First declared source primary, rest fallbacks.
            builder.source(sources.get(0));
            for (int i = 1; i < sources.size(); i++) builder.fallbackSource(sources.get(i));
            if (!defaults.contact().isEmpty()) builder.userAgentContact(defaults.contact());
            String track = trimToNull(entry.getString("track"));
            if (track != null) builder.track(track);
            builder.matchServerVersion(entry.getBoolean("match-server-version", true));
            if (entry.contains("require-hash")) {
                builder.requireHash(entry.getBoolean("require-hash", true));
            }
            // Opt-in no-restart installs for this target. The engine still refuses
            // at runtime when unsafe (Folia, dependents, a bundled native library).
            if (entry.getBoolean("hot-reload", false)) {
                io.github.darkstarworks.pluginpulse.ReloadEngine engine =
                        io.github.darkstarworks.pluginpulse.ReloadEngines.tryLoad();
                if (engine != null) builder.reloadEngine(engine);
            }

            Updater updater = builder.build();
            updater.start();
            newUpdaters.put(name, updater);
            newSubcommands.put(name, new UpdateSubcommand(updater));
            newTargets.put(name, jp);
        } catch (Exception e) {
            String error = e.getMessage() == null ? "" : e.getMessage();
            newSkipped.put(name, SkippedReason.of("skipped.failed-to-start", "failed to start: {error}",
                    Map.of("error", error)));
            getLogger().warning("Could not manage " + name + ": " + error);
        }
    }

    private Plugin findPlugin(String name) {
        Plugin exact = getServer().getPluginManager().getPlugin(name);
        if (exact != null) return exact;
        for (Plugin p : getServer().getPluginManager().getPlugins()) {
            if (p.getName().equalsIgnoreCase(name)) return p;
        }
        return null;
    }

    private synchronized void stopAll() {
        Map<String, Updater> current = this.updaters;
        this.updaters = Map.of();
        this.subcommands = Map.of();
        this.skipped = Map.of();
        this.targets = Map.of();
        current.values().forEach(Updater::shutdown);
    }

    // ==== Command ====

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("setup")) {
            setupCommand.execute(sender, java.util.Arrays.copyOfRange(args, 1, args.length));
            return true;
        }
        if (!sender.hasPermission("pluginpulse.admin")) {
            messages.send(sender, "commands.no-permission", "You don't have permission to manage updates.");
            return true;
        }
        String action = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "list", "status" -> sendStatus(sender);
            case "reload" -> {
                synchronized (this) {
                    if (pendingRestart != null) {
                        pendingRestart.cancel();
                        pendingRestart = null;
                    }
                    stopAll();
                    reloadConfig();
                    messages.reload(this);
                    startAll();
                }
                messages.send(sender, "commands.reloaded",
                        "PluginPulse Companion reloaded: managing {count} plugin(s).",
                        Map.of("count", String.valueOf(updaters.size())));
            }
            case "check", "download", "install", "restore", "apply" -> dispatch(sender, action, args);
            case "ignore", "unignore" -> dispatchVersionAction(sender, action, label, args);
            default -> messages.send(sender, "commands.usage",
                    "Usage: /{label} [list|check|download|apply|ignore|unignore|restore|reload|setup] [plugin|all]",
                    Map.of("label", label));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean isAdmin = sender.hasPermission("pluginpulse.admin");
        boolean canSetup = sender.hasPermission(SetupReminderService.PERMISSION);
        if (!isAdmin) {
            if (!canSetup) return List.of();
            if (args.length <= 1) {
                return filterPrefix(List.of("setup"), args.length == 0 ? "" : args[0]);
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("setup")) {
                return filterPrefix(List.of("start", "continue"), args[1]);
            }
            return List.of();
        }
        if (args.length <= 1) {
            String prefix = args.length == 0 ? "" : args[0];
            return filterPrefix(ACTIONS, prefix);
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        Map<String, Updater> live = this.updaters;
        if (args.length == 2) {
            return switch (action) {
                case "check", "download", "install", "apply", "restore" -> {
                    List<String> options = new ArrayList<>(live.keySet());
                    options.add("all");
                    yield filterPrefix(options, args[1]);
                }
                case "ignore", "unignore" -> filterPrefix(new ArrayList<>(live.keySet()), args[1]);
                case "setup" -> filterPrefix(List.of("start", "continue"), args[1]);
                default -> List.of();
            };
        }
        if (args.length == 3 && "ignore".equals(action)) {
            Updater target = resolveUpdater(live, args[1]);
            if (target != null) {
                UpdateInfo info = target.pendingUpdate() != null ? target.pendingUpdate() : target.heldUpdate();
                if (info != null) {
                    return filterPrefix(List.of(info.version()), args[2]);
                }
            }
        }
        return List.of();
    }

    /** Run an update action against one named target, or "all" (default). */
    private void dispatch(CommandSender sender, String action, String[] args) {
        Map<String, UpdateSubcommand> live = this.subcommands;
        String targetArg = args.length >= 2 ? args[1] : "all";
        if (live.isEmpty()) {
            messages.send(sender, "commands.no-managed", "No plugins are currently being managed.");
            return;
        }
        if ("all".equalsIgnoreCase(targetArg)) {
            live.forEach((name, sub) -> {
                messages.send(sender, "commands.plugin-header", "[{plugin}]", Map.of("plugin", name));
                sub.handle(sender, new String[]{action});
            });
            return;
        }
        UpdateSubcommand sub = resolve(live, targetArg);
        if (sub == null) {
            messages.send(sender, "commands.not-managed-list",
                    "Not a managed plugin: {plugin}. Managed: {managed}",
                    Map.of("plugin", targetArg, "managed", String.join(", ", live.keySet())));
            return;
        }
        sub.handle(sender, new String[]{action});
    }

    /** Run ignore/unignore against one named target and a version. */
    private void dispatchVersionAction(CommandSender sender, String action, String label, String[] args) {
        if (args.length < 3) {
            messages.send(sender, "commands.usage-version",
                    "Usage: /{label} {action} <plugin> <version>",
                    Map.of("label", label, "action", action));
            return;
        }
        Map<String, UpdateSubcommand> live = this.subcommands;
        UpdateSubcommand sub = resolve(live, args[1]);
        if (sub == null) {
            if (live.isEmpty()) {
                messages.send(sender, "commands.not-managed-empty",
                        "Not a managed plugin: {plugin}.",
                        Map.of("plugin", args[1]));
            } else {
                messages.send(sender, "commands.not-managed-list",
                        "Not a managed plugin: {plugin}. Managed: {managed}",
                        Map.of("plugin", args[1], "managed", String.join(", ", live.keySet())));
            }
            return;
        }
        sub.handle(sender, new String[]{action, args[2]});
    }

    /** Case-insensitive lookup of a managed target's command delegate. */
    private static UpdateSubcommand resolve(Map<String, UpdateSubcommand> live, String name) {
        UpdateSubcommand exact = live.get(name);
        if (exact != null) return exact;
        for (Map.Entry<String, UpdateSubcommand> e : live.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) return e.getValue();
        }
        return null;
    }

    private static Updater resolveUpdater(Map<String, Updater> live, String name) {
        Updater exact = live.get(name);
        if (exact != null) return exact;
        for (Map.Entry<String, Updater> e : live.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) return e.getValue();
        }
        return null;
    }

    private void sendStatus(CommandSender sender) {
        Map<String, Updater> live = this.updaters;
        Map<String, SkippedReason> skippedNow = this.skipped;
        messages.send(sender, "commands.status-header",
                "PluginPulse Companion: managing {count} plugin(s):",
                Map.of("count", String.valueOf(live.size())));
        live.forEach((name, updater) -> messages.send(sender, "commands.status-entry",
                " - {plugin}: {status}",
                Map.of("plugin", name),
                Map.of("status", updater.statusLineFor(sender))));
        if (!skippedNow.isEmpty()) {
            messages.send(sender, "commands.skipped-header", "Skipped:");
            skippedNow.forEach((name, why) -> {
                String reason = messages.format(sender, why.key(), why.fallback(), why.args());
                messages.send(sender, "commands.skipped-entry",
                        " - {plugin}: {reason}",
                        Map.of("plugin", name),
                        Map.of("reason", reason));
            });
        }
    }

    // ==== Helpers ====

    /** @return the mode, or null when the entry is explicitly "off". */
    static UpdateMode parseMode(String name) {
        return SourceConfig.parseMode(name);
    }

    /** The contact to send, or empty while a shipped placeholder is still in place. */
    static String contact(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.isEmpty()
                || "you@example.com".equalsIgnoreCase(trimmed)
                || trimmed.startsWith("PASTE-")) {
            return "";
        }
        return trimmed;
    }

    static List<String> filterPrefix(List<String> options, String prefix) {
        if (prefix == null || prefix.isEmpty()) return options;
        String lower = prefix.toLowerCase(Locale.ROOT);
        List<String> matches = new ArrayList<>();
        for (String opt : options) {
            if (opt.toLowerCase(Locale.ROOT).startsWith(lower)) {
                matches.add(opt);
            }
        }
        return matches;
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
