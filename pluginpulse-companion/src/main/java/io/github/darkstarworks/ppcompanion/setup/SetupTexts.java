package io.github.darkstarworks.ppcompanion.setup;

import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/**
 * The tour's wording, read from setup-texts.yml inside the jar. Lines are MiniMessage; on
 * Spigot, which has no MiniMessage, they are sent as plain text.
 */
public final class SetupTexts {

    public static final String FILE_NAME = "setup-texts.yml";

    private final YamlConfiguration texts;

    public SetupTexts(YamlConfiguration texts) {
        this.texts = texts;
    }

    public static SetupTexts load(ClassLoader loader) {
        YamlConfiguration yaml = new YamlConfiguration();
        try (InputStream in = loader.getResourceAsStream(FILE_NAME)) {
            if (in != null) yaml = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            // falls back to the raw keys
        }
        return new SetupTexts(yaml);
    }

    public String template(String key) {
        return texts.getString(key);
    }

    public List<String> lines(String key) {
        String t = template(key);
        if (t == null) return List.of();
        return Arrays.stream(t.stripTrailing().split("\n")).toList();
    }

    public void send(CommandSender sender, String key) {
        String t = template(key);
        if (t == null) t = key;
        for (String line : t.stripTrailing().split("\n")) Rich.send(sender, line);
    }
}
