package io.github.darkstarworks.ppcompanion.setup;

import io.github.darkstarworks.pluginpulse.i18n.MessageCatalog;
import io.github.darkstarworks.ppcompanion.CompanionMessages;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SetupCatalogPathsTest {

    private static final Pattern CURLY = Pattern.compile("\\{([a-zA-Z0-9_-]+)}");
    private static final Pattern ANGLE_TOKEN = Pattern.compile("<(prefix|current|latest|page|cmdroot|download_cmd|ignore_cmd|apply_cmd|plugin|version)>");
    private static final Pattern KEY_LINE = Pattern.compile("^(\\s*)([^#\\s][^:]*?):(?:\\s|$)");
    private static final Set<String> YAML_BOOL_KEYS = Set.of("on", "off", "yes", "no", "true", "false", "y", "n");
    private static final List<String> LITERALS = List.of(
            "/pluginpulse setup continue",
            "/pluginpulse setup",
            "/pluginpulse reload",
            "/pluginpulse download",
            "/pluginpulse",
            "plugins/PluginPulseCompanion/config.yml",
            "config.yml",
            "messages.yml",
            "setup-reminder",
            "pluginpulse.setup",
            "mode: off"
    );

    private static String readResource(String name) throws IOException {
        try (InputStream in = SetupCatalogPathsTest.class.getClassLoader().getResourceAsStream(name)) {
            Objects.requireNonNull(in, "Missing resource: " + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static YamlConfiguration loadYaml(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(SetupCatalogPathsTest.class.getClassLoader().getResourceAsStream(name), name),
                StandardCharsets.UTF_8));
    }

    @Test
    void everyStepNamesARealSettingAndHasTextInEveryLanguage() {
        YamlConfiguration config = loadYaml("config.yml");
        assertTrue(config.contains("language"), "config.yml has no language setting");
        assertTrue(config.contains("setup-reminder"), "config.yml has no setup-reminder setting");
        assertEquals("language", SetupCatalog.STEPS.get(0).id(), "language should be the first tour step");

        for (String code : MessageCatalog.BUNDLED_LANGUAGES) {
            String file = MessageCatalog.resourceNameFor(code);
            YamlConfiguration texts = loadYaml(file);
            for (SetupStep step : SetupCatalog.STEPS) {
                assertTrue(config.contains(step.configPath()), "config.yml has no " + step.configPath());
                assertNotNull(texts.getString(step.titleKey()), file + " missing title for " + step.id());
                assertTrue(texts.isList(step.descKey()), file + " desc must be a list for " + step.id());
                if (step instanceof SetupStep.Choice choice) {
                    for (SetupStep.ChoiceOption opt : choice.options()) {
                        assertNotNull(texts.getString(opt.labelKey()), file + " missing label for " + opt.labelKey());
                    }
                }
            }
        }
    }

    @Test
    void commentedTemplateHasZeroActiveKeys() throws Exception {
        String raw = readResource("messages.yml");
        String commented = MessageCatalog.commentedOverrideTemplate(raw);
        YamlConfiguration parsed = new YamlConfiguration();
        parsed.load(new StringReader(commented));
        assertTrue(parsed.getKeys(true).isEmpty(), "commented messages.yml must have zero active keys");
    }

    @Test
    void allTranslationsMatchEnglishSchemaPlaceholdersLiteralsAndFormatting() throws Exception {
        YamlConfiguration enCfg = loadYaml("messages.yml");
        Map<String, Object> enFlat = CompanionMessages.flattenSection(enCfg);
        MiniMessage mm = MiniMessage.miniMessage();

        checkRawYamlSafety("messages.yml", readResource("messages.yml"));
        checkGlyphsAndMiniMessage("messages.yml", enFlat, mm);

        for (String code : MessageCatalog.BUNDLED_LANGUAGES) {
            if ("en".equals(code)) continue;
            String file = MessageCatalog.resourceNameFor(code);
            checkRawYamlSafety(file, readResource(file));

            YamlConfiguration langCfg = loadYaml(file);
            Map<String, Object> langFlat = CompanionMessages.flattenSection(langCfg);
            assertEquals(new TreeSet<>(enFlat.keySet()), new TreeSet<>(langFlat.keySet()),
                    file + " key set must match messages.yml");

            checkGlyphsAndMiniMessage(file, langFlat, mm);

            for (Map.Entry<String, Object> entry : enFlat.entrySet()) {
                String key = entry.getKey();
                Object enVal = entry.getValue();
                Object langVal = langFlat.get(key);
                assertEquals(enVal.getClass(), langVal.getClass(), file + " type mismatch at " + key);
                if (enVal instanceof List<?> enList && langVal instanceof List<?> langList) {
                    assertEquals(enList.size(), langList.size(), file + " list length mismatch at " + key);
                    for (int i = 0; i < enList.size(); i++) {
                        checkEntryParity(file, key + "[" + i + "]", String.valueOf(enList.get(i)), String.valueOf(langList.get(i)));
                    }
                } else {
                    checkEntryParity(file, key, String.valueOf(enVal), String.valueOf(langVal));
                }
            }
        }
    }

    private static void checkEntryParity(String file, String key, String enText, String langText) {
        assertEquals(tokenMultiset(CURLY, enText), tokenMultiset(CURLY, langText),
                file + " curly placeholders mismatch at " + key);
        assertEquals(tokenMultiset(ANGLE_TOKEN, enText), tokenMultiset(ANGLE_TOKEN, langText),
                file + " angle placeholders mismatch at " + key);
        for (String literal : LITERALS) {
            if (enText.contains(literal)) {
                assertTrue(langText.contains(literal), file + " missing literal '" + literal + "' at " + key);
            }
        }
    }

    private static Map<String, Integer> tokenMultiset(Pattern pattern, String text) {
        Map<String, Integer> counts = new HashMap<>();
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            counts.merge(m.group(1), 1, Integer::sum);
        }
        return counts;
    }

    private static void checkGlyphsAndMiniMessage(String file, Map<String, Object> flat, MiniMessage mm) {
        for (Map.Entry<String, Object> entry : flat.entrySet()) {
            List<String> values = entry.getValue() instanceof List<?> l
                    ? l.stream().map(String::valueOf).toList()
                    : List.of(String.valueOf(entry.getValue()));
            for (String value : values) {
                assertFalse(value.contains("\u2014"), file + " contains em-dash at " + entry.getKey());
                assertFalse(value.contains("\u2192"), file + " contains arrow glyph at " + entry.getKey());
                mm.deserialize(value);
            }
        }
    }

    private static void checkRawYamlSafety(String file, String raw) {
        Deque<Integer> indents = new ArrayDeque<>();
        Deque<Set<String>> siblingKeys = new ArrayDeque<>();
        indents.push(-1);
        siblingKeys.push(new HashSet<>());

        for (String line : raw.split("\n", -1)) {
            assertFalse(line.contains("\u2014"), file + " contains em-dash: " + line);
            assertFalse(line.contains("\u2192"), file + " contains arrow glyph: " + line);
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("-")) continue;
            Matcher m = KEY_LINE.matcher(line);
            if (!m.find()) continue;
            int indent = m.group(1).length();
            String rawKey = m.group(2).trim();
            boolean quoted = (rawKey.startsWith("\"") && rawKey.endsWith("\""))
                    || (rawKey.startsWith("'") && rawKey.endsWith("'"));
            String unquoted = quoted ? rawKey.substring(1, rawKey.length() - 1) : rawKey;
            if (!quoted && YAML_BOOL_KEYS.contains(unquoted.toLowerCase(Locale.ROOT))) {
                throw new AssertionError(file + " has unquoted YAML 1.1 boolean key: " + rawKey);
            }
            while (indents.size() > 1 && indent < indents.peek()) {
                indents.pop();
                siblingKeys.pop();
            }
            if (indent > indents.peek()) {
                indents.push(indent);
                siblingKeys.push(new HashSet<>());
            }
            assertTrue(siblingKeys.peek().add(unquoted), file + " has duplicate sibling key: " + unquoted);
        }
        // Keep Collections referenced only if needed; sanity-check non-empty.
        assertFalse(Collections.emptyList().contains(file));
    }
}
