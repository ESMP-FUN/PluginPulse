package io.github.darkstarworks.ppcompanion.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import io.github.darkstarworks.pluginpulse.UpdateInfo;
import io.github.darkstarworks.pluginpulse.UpdateMode;
import io.github.darkstarworks.pluginpulse.engine.ConfigView;
import io.github.darkstarworks.pluginpulse.engine.SourceConfig;
import io.github.darkstarworks.pluginpulse.i18n.MessageCatalog;
import io.github.darkstarworks.pluginpulse.i18n.MessageStore;
import io.github.darkstarworks.pluginpulse.notify.NoticeTemplates;
import io.github.darkstarworks.pluginpulse.source.HttpSupport;
import io.github.darkstarworks.pluginpulse.source.UpdateSource;
import io.github.darkstarworks.pluginpulse.velocity.JulBridge;
import io.github.darkstarworks.pluginpulse.velocity.VelocityUpdater;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.slf4j.Logger;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.BaseConstructor;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The companion for Velocity proxies. Reads {@code config.yml} and drives a
 * {@link VelocityUpdater} for each configured and installed plugin, without
 * any change to those plugins.
 */
public final class CompanionVelocity {

    static final String PERMISSION = "pluginpulse.admin";
    private static final List<String> ACTIONS =
            List.of("list", "check", "download", "ignore", "unignore", "restore", "reload");

    /** Reason a configured plugin entry was skipped, localized when shown to a sender. */
    private record SkippedReason(String key, String fallback, Map<String, String> args) {
        static SkippedReason of(String key, String fallback) {
            return new SkippedReason(key, fallback, Map.of());
        }

        static SkippedReason of(String key, String fallback, Map<String, String> args) {
            return new SkippedReason(key, fallback, args);
        }
    }

    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataDirectory;
    private final MessageStore messageStore = new MessageStore(MessageCatalog.empty());
    private final Object messagesLock = new Object();
    /** Immutable snapshots swapped on start/reload/stop so async command threads never race. */
    private volatile Map<String, VelocityUpdater> updaters = Map.of();
    private volatile Map<String, SkippedReason> skipped = Map.of();
    private HttpSupport.SharedClient sharedHttp;

    @Inject
    public CompanionVelocity(ProxyServer proxy, Logger logger, @DataDirectory Path dataDirectory) {
        this.proxy = proxy;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    @Subscribe
    public void onInitialize(ProxyInitializeEvent event) {
        // Not /pluginpulse: the proxy would catch it before it reaches the
        // Paper companion on the servers behind it.
        CommandMeta meta = proxy.getCommandManager().metaBuilder("pulseproxy")
                .aliases("ppp").plugin(this).build();
        proxy.getCommandManager().register(meta, new PulseCommand());
        sharedHttp = new HttpSupport.SharedClient();
        // Every plugin has loaded by the time the proxy initialises, so the
        // targets can be looked up straight away.
        startAll();
    }

    @Subscribe
    public void onShutdown(ProxyShutdownEvent event) {
        stopAll(true);
        if (sharedHttp != null) {
            sharedHttp.close();
            sharedHttp = null;
        }
    }

    private synchronized void startAll() {
        ConfigView config = loadConfig();
        reloadMessages(config);
        String contact = contact(config);
        long intervalHours = Math.max(1L, config.number("check-interval-hours", 6L));
        boolean holdNew = config.bool("hold-new-updates", false);
        long holdHours = Math.max(1L, config.number("hold-new-updates-hours", 18L));
        String defaultMode = config.string("default-mode", "notify");

        Map<String, VelocityUpdater> newUpdaters = new LinkedHashMap<>();
        Map<String, SkippedReason> newSkipped = new LinkedHashMap<>();

        Map<?, ?> plugins = config.get("plugins") instanceof Map<?, ?> m ? m : Map.of();
        if (plugins.isEmpty()) {
            this.updaters = Map.of();
            this.skipped = Map.of();
            logger.info("No plugins configured yet: edit config.yml and run /pulseproxy reload.");
            return;
        }
        Defaults defaults = new Defaults(contact, intervalHours, holdNew, holdHours, defaultMode,
                (int) config.number("backup-retention", 3L));
        for (Map.Entry<?, ?> e : plugins.entrySet()) {
            String name = String.valueOf(e.getKey());
            if (!(e.getValue() instanceof Map<?, ?> entry)) {
                newSkipped.put(name, SkippedReason.of("skipped.malformed",
                        "this entry is not set up right in config.yml"));
                continue;
            }
            startTarget(name, ConfigView.of(entry), defaults, newUpdaters, newSkipped);
        }
        this.updaters = Collections.unmodifiableMap(newUpdaters);
        this.skipped = Collections.unmodifiableMap(newSkipped);
        logger.info("Managing {} plugin(s); {} skipped.", newUpdaters.size(), newSkipped.size());
    }

    /** The top-level config values every entry starts from before its own overrides. */
    private record Defaults(String contact, long intervalHours, boolean holdNew, long holdHours,
                            String defaultMode, int backupRetention) {
    }

    private void startTarget(String name, ConfigView entry, Defaults defaults,
                             Map<String, VelocityUpdater> newUpdaters,
                             Map<String, SkippedReason> newSkipped) {
        PluginContainer target = findPlugin(name).orElse(null);
        if (target == null) {
            newSkipped.put(name, SkippedReason.of("skipped.not-installed",
                    "not installed (use the id or name shown by /velocity plugins)"));
            return;
        }
        String id = target.getDescription().getId();
        if (newUpdaters.containsKey(id)) {
            newSkipped.put(name, SkippedReason.of("skipped.duplicate",
                    "duplicate entry for {target}", Map.of("target", id)));
            return;
        }
        if (target.getDescription().getSource().isEmpty()) {
            newSkipped.put(name, SkippedReason.of("skipped.built-in",
                    "built into the proxy, so it can't be updated"));
            return;
        }

        List<UpdateSource> sources = SourceConfig.sources(entry, SourceConfig.Platform.VELOCITY,
                JulBridge.wrap(logger), name, "for this entry");
        if (sources.isEmpty()) {
            newSkipped.put(name, SkippedReason.of("skipped.no-source",
                    "no modrinth/github/hangar/builtbybit/jenkins source configured"));
            return;
        }
        String modeName = entry.string("mode", defaults.defaultMode());
        if (!SourceConfig.isKnownMode(modeName)) {
            logger.warn("{}: unknown mode '{}', using 'notify'.", name, modeName);
        }
        UpdateMode mode = SourceConfig.parseMode(modeName);
        if (mode == null) {
            newSkipped.put(name, SkippedReason.of("skipped.mode-off", "mode: off"));
            return;
        }
        boolean holdNew = entry.bool("hold-new-updates", defaults.holdNew());
        long holdHours = Math.max(1L, entry.number("hold-new-updates-hours", defaults.holdHours()));

        try {
            String safeId = id.replaceAll("[^A-Za-z0-9._+\\-]", "");
            VelocityUpdater.Builder builder = VelocityUpdater.builder(proxy, this, target)
                    .logger(logger)
                    .mode(mode)
                    .checkInterval(Duration.ofHours(defaults.intervalHours()))
                    .minimumReleaseAge(holdNew ? Duration.ofHours(holdHours) : Duration.ZERO)
                    // The companion owns the /pulseproxy command, and one
                    // permission covers every managed plugin.
                    .selfRegisterCommand(false)
                    .permission(PERMISSION)
                    .prefix("<gold>[" + name + "]</gold>")
                    .backupRetention((int) entry.number("backup-retention", defaults.backupRetention()))
                    .messages(messageStore);
            if (sharedHttp != null) {
                builder.sharedHttpClient(sharedHttp);
            }
            if (!safeId.isEmpty()) {
                builder.noticeCommands(
                        "/pulseproxy download " + safeId,
                        "/pulseproxy ignore " + safeId + " <latest>");
            }
            String changelogUrl = entry.string("changelog-url");
            if (changelogUrl != null) builder.changelogUrl(changelogUrl);
            builder.source(sources.get(0));
            for (int i = 1; i < sources.size(); i++) builder.fallbackSource(sources.get(i));
            if (!defaults.contact().isEmpty()) builder.userAgentContact(defaults.contact());
            String track = entry.string("track");
            if (track != null) builder.track(track);
            if (entry.has("require-hash")) builder.requireHash(entry.bool("require-hash", true));
            if (entry.bool("hot-reload", false)) {
                logger.info("{}: Velocity can't swap a plugin while it runs, so its updates are installed "
                        + "when the proxy shuts down.", name);
            }

            VelocityUpdater updater = builder.build();
            updater.start();
            newUpdaters.put(id, updater);
        } catch (Exception e) {
            String error = e.getMessage() == null ? "" : e.getMessage();
            newSkipped.put(name, SkippedReason.of("skipped.failed-to-start",
                    "failed to start: {error}", Map.of("error", error)));
            logger.warn("Could not manage {}: {}", name, error);
        }
    }

    /** By id first (what Velocity uses), then by display name, ignoring case. */
    private Optional<PluginContainer> findPlugin(String key) {
        Optional<PluginContainer> byId = proxy.getPluginManager().getPlugin(key.toLowerCase(Locale.ROOT));
        if (byId.isPresent()) return byId;
        return proxy.getPluginManager().getPlugins().stream()
                .filter(p -> p.getDescription().getName().map(key::equalsIgnoreCase).orElse(false))
                .findFirst();
    }

    /** @param applyStaged true while the proxy stops, so downloaded updates go in place */
    private synchronized void stopAll(boolean applyStaged) {
        Map<String, VelocityUpdater> current = this.updaters;
        this.updaters = Map.of();
        this.skipped = Map.of();
        current.values().forEach(u -> u.shutdown(applyStaged));
    }

    // ==== Config ====

    private ConfigView loadConfig() {
        Path file = dataDirectory.resolve("config.yml");
        try {
            if (!Files.exists(file)) {
                Files.createDirectories(dataDirectory);
                try (InputStream in = getClass().getResourceAsStream("/config.yml")) {
                    if (in != null) Files.copy(in, file);
                }
            }
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                Object parsed = safeYaml().load(reader);
                return ConfigView.of(parsed instanceof Map<?, ?> m ? m : Map.of());
            }
        } catch (Exception e) {
            logger.warn("Could not read config.yml, so no plugins are managed: {}", e.getMessage());
            return ConfigView.of(Map.of());
        }
    }

    private void reloadMessages(ConfigView config) {
        synchronized (messagesLock) {
            Path diskFile = dataDirectory.resolve("messages.yml");
            try {
                if (!Files.exists(diskFile)) {
                    Files.createDirectories(dataDirectory);
                    String rawEnglish = readResource("messages.yml");
                    if (rawEnglish != null) {
                        writeAtomic(diskFile, MessageCatalog.commentedOverrideTemplate(rawEnglish));
                    }
                }
            } catch (IOException e) {
                logger.warn("[Messages] Could not create messages.yml: {}", e.getMessage());
            }

            Map<String, Object> customFlat = loadDiskMessages(diskFile);
            Map<String, Object> englishFlat = loadBundledMessages("messages.yml");
            Map<String, Map<String, Object>> bundledByLang = new LinkedHashMap<>();
            for (String code : MessageCatalog.BUNDLED_LANGUAGES) {
                if ("en".equals(code)) continue;
                Map<String, Object> loaded = loadBundledMessages(MessageCatalog.resourceNameFor(code));
                if (!loaded.isEmpty()) {
                    bundledByLang.put(code, loaded);
                }
            }

            String configured = config.string("language", "en");
            MessageCatalog catalog = MessageCatalog.build(
                    customFlat,
                    englishFlat,
                    bundledByLang,
                    configured,
                    unknown -> logger.warn("[Messages] Unknown language '{}' in config.yml; using English.", unknown),
                    missing -> logger.warn("[Messages] Bundled translation for '{}' is missing; using English.", missing)
            );
            messageStore.update(catalog);

            if (catalog.ignoreUnmodifiedDefaults()
                    && (catalog.isPerPlayer() || !"en".equals(catalog.defaultLanguage()))) {
                logger.info("[Messages] Using bundled language for untouched entries in messages.yml; edited lines still override it.");
            }
        }
    }

    private Map<String, Object> loadDiskMessages(Path file) {
        if (!Files.isRegularFile(file)) return Map.of();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Object parsed = safeYaml().load(reader);
            return parsed instanceof Map<?, ?> m ? MessageCatalog.flatten(m) : Map.of();
        } catch (Exception e) {
            logger.warn("[Messages] Could not parse messages.yml: {}", e.getMessage());
            return Map.of();
        }
    }

    private Map<String, Object> loadBundledMessages(String name) {
        try {
            String raw = readResource(name);
            if (raw == null) return Map.of();
            return MessageCatalog.flatten(parse(raw));
        } catch (Exception e) {
            logger.warn("[Messages] Could not parse bundled resource '{}': {}", name, e.getMessage());
            return Map.of();
        }
    }

    private String readResource(String name) throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/" + name)) {
            if (in == null) return null;
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void writeAtomic(Path file, String content) throws IOException {
        Path tmp = Files.createTempFile(file.toAbsolutePath().getParent(), "messages-", ".tmp");
        try {
            Files.writeString(tmp, content, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFailed) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    // ==== Command ====

    private final class PulseCommand implements SimpleCommand {

        @Override
        public boolean hasPermission(Invocation invocation) {
            return invocation.source().hasPermission(PERMISSION);
        }

        @Override
        public void execute(Invocation invocation) {
            CommandSource sender = invocation.source();
            String[] args = invocation.arguments();
            String action = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
            switch (action) {
                case "list", "status" -> sendStatus(sender);
                case "reload" -> {
                    synchronized (CompanionVelocity.this) {
                        stopAll(false);
                        startAll();
                    }
                    say(sender, "commands.reloaded",
                            "PluginPulse Companion reloaded: managing {count} plugin(s).",
                            Map.of("count", String.valueOf(updaters.size())));
                }
                case "check", "download", "install", "restore", "apply" -> dispatch(sender, action, args);
                case "ignore", "unignore" -> dispatchVersionAction(sender, action, invocation.alias(), args);
                default -> say(sender, "commands.usage",
                        "Usage: /{label} [list|check|download|ignore|unignore|restore|reload] [plugin|all]",
                        Map.of("label", invocation.alias()));
            }
        }

        @Override
        public List<String> suggest(Invocation invocation) {
            if (!hasPermission(invocation)) {
                return List.of();
            }
            String[] args = invocation.arguments();
            if (args.length <= 1) {
                return filterPrefix(ACTIONS, args.length == 0 ? "" : args[0]);
            }
            String action = args[0].toLowerCase(Locale.ROOT);
            Map<String, VelocityUpdater> live = updaters;
            if (args.length == 2) {
                return switch (action) {
                    case "check", "download", "install", "restore", "apply" -> {
                        List<String> names = new ArrayList<>(live.keySet());
                        names.add("all");
                        yield filterPrefix(names, args[1]);
                    }
                    case "ignore", "unignore" -> filterPrefix(new ArrayList<>(live.keySet()), args[1]);
                    default -> List.of();
                };
            }
            if (args.length == 3 && "ignore".equals(action)) {
                VelocityUpdater target = resolve(live, args[1]);
                if (target != null) {
                    UpdateInfo info = target.pendingUpdate() != null ? target.pendingUpdate() : target.heldUpdate();
                    if (info != null) {
                        return filterPrefix(List.of(info.version()), args[2]);
                    }
                }
            }
            return List.of();
        }
    }

    /** Run an update action against one named target, or "all" (default). */
    private void dispatch(CommandSource sender, String action, String[] args) {
        Map<String, VelocityUpdater> live = this.updaters;
        String targetArg = args.length >= 2 ? args[1] : "all";
        if (live.isEmpty()) {
            say(sender, "commands.no-managed", "No plugins are currently being managed.");
            return;
        }
        if ("all".equalsIgnoreCase(targetArg)) {
            live.forEach((id, updater) -> {
                say(sender, "commands.plugin-header", "[{plugin}]", Map.of("plugin", id));
                updater.handle(sender, new String[]{action});
            });
            return;
        }
        VelocityUpdater updater = resolve(live, targetArg);
        if (updater == null) {
            say(sender, "commands.not-managed-list",
                    "Not a managed plugin: {plugin}. Managed: {managed}",
                    Map.of("plugin", targetArg, "managed", String.join(", ", live.keySet())));
            return;
        }
        updater.handle(sender, new String[]{action});
    }

    private void dispatchVersionAction(CommandSource sender, String action, String alias, String[] args) {
        if (args.length < 3) {
            say(sender, "commands.usage-version",
                    "Usage: /{label} {action} <plugin> <version>",
                    Map.of("label", alias, "action", action));
            return;
        }
        Map<String, VelocityUpdater> live = this.updaters;
        VelocityUpdater updater = resolve(live, args[1]);
        if (updater == null) {
            if (live.isEmpty()) {
                say(sender, "commands.not-managed-empty",
                        "Not a managed plugin: {plugin}.",
                        Map.of("plugin", args[1]));
            } else {
                say(sender, "commands.not-managed-list",
                        "Not a managed plugin: {plugin}. Managed: {managed}",
                        Map.of("plugin", args[1], "managed", String.join(", ", live.keySet())));
            }
            return;
        }
        updater.handle(sender, new String[]{action, args[2]});
    }

    private VelocityUpdater resolve(Map<String, VelocityUpdater> live, String name) {
        VelocityUpdater exact = live.get(name.toLowerCase(Locale.ROOT));
        if (exact != null) return exact;
        return findPlugin(name).map(p -> live.get(p.getDescription().getId())).orElse(null);
    }

    private void sendStatus(CommandSource sender) {
        Map<String, VelocityUpdater> live = this.updaters;
        Map<String, SkippedReason> skippedNow = this.skipped;
        say(sender, "commands.status-header",
                "PluginPulse Companion: managing {count} plugin(s):",
                Map.of("count", String.valueOf(live.size())));
        live.forEach((id, updater) -> say(sender, "commands.status-entry",
                " - {plugin}: {status}",
                Map.of("plugin", id),
                Map.of("status", updater.statusLineFor(sender))));
        if (!skippedNow.isEmpty()) {
            say(sender, "commands.skipped-header", "Skipped:");
            skippedNow.forEach((name, why) -> {
                String reason = format(sender, why.key(), why.fallback(), why.args(), Map.of());
                say(sender, "commands.skipped-entry",
                        " - {plugin}: {reason}",
                        Map.of("plugin", name),
                        Map.of("reason", reason));
            });
        }
    }

    private static List<String> filterPrefix(List<String> options, String prefix) {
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

    private String format(CommandSource sender, String key, String fallback,
                          Map<String, String> rawArgs, Map<String, String> trustedArgs) {
        return messageStore.formatEscaped(key, fallback, VelocityUpdater.senderLocale(sender),
                rawArgs, trustedArgs, CompanionVelocity::escapeTags);
    }

    private void say(CommandSource sender, String key, String fallback) {
        say(sender, key, fallback, Map.of(), Map.of());
    }

    private void say(CommandSource sender, String key, String fallback, Map<String, String> rawArgs) {
        say(sender, key, fallback, rawArgs, Map.of());
    }

    private void say(CommandSource sender, String key, String fallback,
                     Map<String, String> rawArgs, Map<String, String> trustedArgs) {
        String rendered = format(sender, key, fallback, rawArgs, trustedArgs);
        sender.sendMessage(MiniMessage.miniMessage().deserialize(rendered));
    }

    private static String escapeTags(String text) {
        return MiniMessage.miniMessage().escapeTags(NoticeTemplates.safePlain(text));
    }

    /** The contact to send, or empty while the shipped placeholder is still in place. */
    static String contact(ConfigView config) {
        String contact = config.string("user-agent-contact", "");
        return contact.startsWith("PASTE-") || "you@example.com".equalsIgnoreCase(contact) ? "" : contact;
    }

    static Map<?, ?> parse(String yaml) {
        Object parsed = safeYaml().load(yaml);
        return parsed instanceof Map<?, ?> m ? m : Map.of();
    }

    /** Create a SafeConstructor Yaml compatible with both SnakeYAML 1.x (Velocity) and 2.x. */
    private static Yaml safeYaml() {
        try {
            return new Yaml((BaseConstructor) SafeConstructor.class.getConstructor().newInstance());
        } catch (ReflectiveOperationException ignored) {
            try {
                Class<?> loaderOptionsClass = Class.forName("org.yaml.snakeyaml.LoaderOptions");
                Object options = loaderOptionsClass.getConstructor().newInstance();
                return new Yaml((BaseConstructor) SafeConstructor.class
                        .getConstructor(loaderOptionsClass).newInstance(options));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Could not initialize SafeConstructor for SnakeYAML", e);
            }
        }
    }
}
