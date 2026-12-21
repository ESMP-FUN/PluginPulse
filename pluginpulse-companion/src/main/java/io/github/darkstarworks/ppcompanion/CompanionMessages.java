package io.github.darkstarworks.ppcompanion;

import io.github.darkstarworks.pluginpulse.i18n.MessageCatalog;
import io.github.darkstarworks.pluginpulse.i18n.MessageResolver;
import io.github.darkstarworks.pluginpulse.i18n.MessageStore;
import io.github.darkstarworks.pluginpulse.notify.NoticeTemplates;
import io.github.darkstarworks.pluginpulse.Updater;
import io.github.darkstarworks.ppcompanion.setup.Rich;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads bundled translations and optional user overrides from
 * {@code plugins/PluginPulseCompanion/messages.yml}. On first start a commented
 * template is written so changing {@code language:} in {@code config.yml} works
 * right away without English defaults shadowing translations.
 */
public final class CompanionMessages {

    private final MessageStore store = new MessageStore(MessageCatalog.empty());
    private final Object lock = new Object();

    public MessageResolver resolver() {
        return store;
    }

    public void reload(JavaPlugin plugin) {
        synchronized (lock) {
            Path dataDir = plugin.getDataFolder().toPath();
            Path diskFile = dataDir.resolve("messages.yml");
            try {
                if (!Files.exists(diskFile)) {
                    Files.createDirectories(dataDir);
                    String rawEnglish = readResource(plugin.getClass().getClassLoader(), "messages.yml");
                    if (rawEnglish != null) {
                        writeAtomic(diskFile, MessageCatalog.commentedOverrideTemplate(rawEnglish));
                    }
                }
            } catch (IOException e) {
                plugin.getLogger().warning("[Messages] Could not create messages.yml: " + e.getMessage());
            }

            Map<String, Object> customFlat = loadDiskYaml(plugin, diskFile);
            Map<String, Object> englishFlat = loadBundledYaml(plugin, "messages.yml");
            Map<String, Map<String, Object>> bundledByLang = new LinkedHashMap<>();
            for (String code : MessageCatalog.BUNDLED_LANGUAGES) {
                if ("en".equals(code)) continue;
                String name = MessageCatalog.resourceNameFor(code);
                Map<String, Object> loaded = loadBundledYaml(plugin, name);
                if (!loaded.isEmpty()) {
                    bundledByLang.put(code, loaded);
                }
            }

            String configured = plugin.getConfig().getString("language", "en");
            MessageCatalog catalog = MessageCatalog.build(
                    customFlat,
                    englishFlat,
                    bundledByLang,
                    configured,
                    unknown -> plugin.getLogger().warning(
                            "[Messages] Unknown language '" + unknown + "' in config.yml; using English."),
                    missing -> plugin.getLogger().warning(
                            "[Messages] Bundled translation for '" + missing + "' is missing; using English.")
            );
            store.update(catalog);

            if (catalog.ignoreUnmodifiedDefaults()
                    && (catalog.isPerPlayer() || !"en".equals(catalog.defaultLanguage()))) {
                plugin.getLogger().info(
                        "[Messages] Using bundled language for untouched entries in messages.yml; edited lines still override it.");
            }
        }
    }

    public String format(CommandSender sender, String key, String fallback, Map<String, String> rawArgs) {
        return format(sender, key, fallback, rawArgs, Map.of());
    }

    public String format(CommandSender sender, String key, String fallback,
                         Map<String, String> rawArgs, Map<String, String> trustedArgs) {
        String locale = Updater.senderLocale(sender);
        if (Rich.ADVENTURE) {
            return store.formatEscaped(key, fallback, locale, rawArgs, trustedArgs, Rich::escapeTags);
        }
        return store.formatPlain(key, fallback, locale, rawArgs, trustedArgs, NoticeTemplates::stripTags);
    }

    public void send(CommandSender sender, String key, String fallback) {
        send(sender, key, fallback, Map.of(), Map.of());
    }

    public void send(CommandSender sender, String key, String fallback, Map<String, String> rawArgs) {
        send(sender, key, fallback, rawArgs, Map.of());
    }

    public void send(CommandSender sender, String key, String fallback,
                     Map<String, String> rawArgs, Map<String, String> trustedArgs) {
        String rendered = format(sender, key, fallback, rawArgs, trustedArgs);
        if (Rich.ADVENTURE) {
            Rich.send(sender, rendered);
        } else {
            sender.sendMessage(rendered);
        }
    }

    private static Map<String, Object> loadDiskYaml(JavaPlugin plugin, Path file) {
        if (!Files.isRegularFile(file)) return Map.of();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.load(reader);
            return flattenSection(yaml);
        } catch (Exception e) {
            plugin.getLogger().warning("[Messages] Could not parse messages.yml: " + e.getMessage());
            return Map.of();
        }
    }

    private static Map<String, Object> loadBundledYaml(JavaPlugin plugin, String name) {
        try (InputStream in = plugin.getClass().getClassLoader().getResourceAsStream(name)) {
            if (in == null) return Map.of();
            try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                YamlConfiguration yaml = new YamlConfiguration();
                yaml.load(reader);
                return flattenSection(yaml);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("[Messages] Could not parse bundled resource '" + name + "': " + e.getMessage());
            return Map.of();
        }
    }

    public static Map<String, Object> flattenSection(ConfigurationSection section) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (section == null) return out;
        for (String key : section.getKeys(true)) {
            if (section.isConfigurationSection(key)) continue;
            if (section.isList(key)) {
                out.put(key, List.copyOf(section.getStringList(key)));
            } else {
                Object val = section.get(key);
                if (val != null) {
                    out.put(key, String.valueOf(val));
                }
            }
        }
        return out;
    }

    private static String readResource(ClassLoader loader, String name) throws IOException {
        try (InputStream in = loader.getResourceAsStream(name)) {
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
}
