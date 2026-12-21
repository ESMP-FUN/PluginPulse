package io.github.darkstarworks.ppcompanion.velocity;

import io.github.darkstarworks.pluginpulse.engine.ConfigView;
import io.github.darkstarworks.pluginpulse.i18n.MessageCatalog;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompanionVelocityMessagesTest {

    private static final Pattern CURLY = Pattern.compile("\\{([a-zA-Z0-9_-]+)}");
    private static final Pattern ANGLE_TOKEN = Pattern.compile("<(prefix|current|latest|page|cmdroot|download_cmd|ignore_cmd|apply_cmd|plugin|version)>");
    private static final Pattern KEY_LINE = Pattern.compile("^(\\s*)([^#\\s][^:]*?):(?:\\s|$)");
    private static final Set<String> YAML_BOOL_KEYS = Set.of("on", "off", "yes", "no", "true", "false", "y", "n");
    private static final List<String> LITERALS = List.of(
            "/pulseproxy reload",
            "/pulseproxy",
            "/velocity plugins",
            "config.yml",
            "messages.yml",
            "mode: off"
    );

    private static String readResource(String name) throws IOException {
        try (InputStream in = CompanionVelocityMessagesTest.class.getClassLoader().getResourceAsStream(name)) {
            Objects.requireNonNull(in, "Missing resource: " + name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void configDefaultsToEnglish() throws IOException {
        ConfigView config = ConfigView.of(CompanionVelocity.parse(readResource("config.yml")));
        assertEquals("en", config.string("language"));
    }

    @Test
    void commentedTemplateHasZeroActiveKeys() throws IOException {
        String commented = MessageCatalog.commentedOverrideTemplate(readResource("messages.yml"));
        assertTrue(CompanionVelocity.parse(commented).isEmpty());
    }

    @Test
    void allTranslationsMatchEnglishSchemaPlaceholdersLiteralsAndFormatting() throws IOException {
        String enRaw = readResource("messages.yml");
        checkRawYamlSafety("messages.yml", enRaw);
        Map<String, Object> enFlat = MessageCatalog.flatten(CompanionVelocity.parse(enRaw));
        MiniMessage mm = MiniMessage.miniMessage();
        checkGlyphsAndMiniMessage("messages.yml", enFlat, mm);

        for (String code : MessageCatalog.BUNDLED_LANGUAGES) {
            if ("en".equals(code)) continue;
            String file = MessageCatalog.resourceNameFor(code);
            String raw = readResource(file);
            checkRawYamlSafety(file, raw);

            Map<String, Object> langFlat = MessageCatalog.flatten(CompanionVelocity.parse(raw));
            assertEquals(new TreeSet<>(enFlat.keySet()), new TreeSet<>(langFlat.keySet()),
                    file + " key set must match messages.yml");

            checkGlyphsAndMiniMessage(file, langFlat, mm);

            for (Map.Entry<String, Object> entry : enFlat.entrySet()) {
                String key = entry.getKey();
                Object enVal = entry.getValue();
                Object langVal = langFlat.get(key);
                assertEquals(enVal.getClass(), langVal.getClass(), file + " type mismatch at " + key);
                checkEntryParity(file, key, String.valueOf(enVal), String.valueOf(langVal));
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
            String value = String.valueOf(entry.getValue());
            assertFalse(value.contains("\u2014"), file + " contains em-dash at " + entry.getKey());
            assertFalse(value.contains("\u2192"), file + " contains arrow glyph at " + entry.getKey());
            mm.deserialize(value);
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
    }
}
