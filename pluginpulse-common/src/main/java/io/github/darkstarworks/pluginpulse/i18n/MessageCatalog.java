package io.github.darkstarworks.pluginpulse.i18n;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Immutable snapshot of bundled translations and optional user overrides from
 * {@code messages.yml}. Free of platform and YAML dependencies so both Paper
 * and Velocity share the same lookup, fallback and override rules.
 */
public final class MessageCatalog implements MessageResolver {

    public static final List<String> BUNDLED_LANGUAGES = List.of("en", "pt_br", "es", "de", "ru", "pl");

    private static final MessageCatalog EMPTY = new MessageCatalog(
            Map.of(), Map.of(), Map.of(), "en", false, false);

    private final Map<String, Object> custom;
    private final Map<String, Object> english;
    private final Map<String, Map<String, Object>> bundled;
    private final String defaultLang;
    private final boolean perPlayer;
    private final boolean ignoreUnmodifiedDefaults;

    private MessageCatalog(Map<String, Object> custom,
                           Map<String, Object> english,
                           Map<String, Map<String, Object>> bundled,
                           String defaultLang,
                           boolean perPlayer,
                           boolean ignoreUnmodifiedDefaults) {
        this.custom = custom;
        this.english = english;
        this.bundled = bundled;
        this.defaultLang = defaultLang;
        this.perPlayer = perPlayer;
        this.ignoreUnmodifiedDefaults = ignoreUnmodifiedDefaults;
    }

    public static MessageCatalog empty() {
        return EMPTY;
    }

    public static String resourceNameFor(String code) {
        return "en".equals(code) ? "messages.yml" : "messages_" + code + ".yml";
    }

    /**
     * Normalize a Minecraft or config locale code (for example {@code pt-BR} or
     * {@code de_AT}) to one of {@link #BUNDLED_LANGUAGES}, or {@code null} when
     * no bundled translation matches.
     */
    public static String normalizeCode(String raw) {
        if (raw == null) return null;
        String code = raw.trim().toLowerCase(Locale.ROOT).replace('-', '_');
        if (code.isEmpty()) return null;
        if ("en".equals(code) || code.startsWith("en_")) return "en";
        if (BUNDLED_LANGUAGES.contains(code)) return code;
        if ("pt".equals(code) || code.startsWith("pt_")) return "pt_br";
        int sep = code.indexOf('_');
        if (sep > 0) {
            String base = code.substring(0, sep);
            if (BUNDLED_LANGUAGES.contains(base)) return base;
        }
        return null;
    }

    /**
     * Convert a YAML file into a commented override template: every non-blank,
     * non-comment line is prefixed with {@code "# "} so it has zero active keys
     * until an admin uncomments the section and lines they want to override.
     */
    public static String commentedOverrideTemplate(String rawYaml) {
        String normalized = rawYaml.replace("\r\n", "\n").replace("\r", "\n");
        String[] lines = normalized.split("\n", -1);
        StringBuilder out = new StringBuilder(normalized.length() + lines.length * 2);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) out.append('\n');
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                out.append(line);
            } else {
                out.append("# ").append(line);
            }
        }
        return out.toString();
    }

    /**
     * Flatten a parsed YAML map into dot-separated keys holding either a
     * {@code String} or an immutable {@code List<String>}.
     */
    public static Map<String, Object> flatten(Map<?, ?> root) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (root != null) {
            flattenInto("", root, out);
        }
        return Collections.unmodifiableMap(out);
    }

    private static void flattenInto(String prefix, Map<?, ?> map, Map<String, Object> out) {
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) continue;
            String key = prefix.isEmpty()
                    ? String.valueOf(entry.getKey())
                    : prefix + "." + entry.getKey();
            Object value = entry.getValue();
            if (value instanceof Map<?, ?> nested) {
                flattenInto(key, nested, out);
            } else if (value instanceof List<?> list) {
                List<String> items = new ArrayList<>(list.size());
                for (Object item : list) {
                    if (item != null) items.add(String.valueOf(item));
                }
                out.put(key, List.copyOf(items));
            } else {
                out.put(key, String.valueOf(value));
            }
        }
    }

    /**
     * Build a catalog from flattened maps. If half or more of the English keys
     * appear verbatim in {@code customFlat}, untouched English copies fall
     * through to the bundled language so old full-copy {@code messages.yml}
     * files still pick up translations.
     */
    public static MessageCatalog build(Map<String, Object> customFlat,
                                       Map<String, Object> englishFlat,
                                       Map<String, Map<String, Object>> bundledByLang,
                                       String language,
                                       Consumer<String> onUnknown,
                                       Consumer<String> onMissingBundled) {
        Map<String, Object> custom = customFlat == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(customFlat));
        Map<String, Object> english = englishFlat == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(englishFlat));
        Map<String, Map<String, Object>> bundled = new LinkedHashMap<>();
        if (bundledByLang != null) {
            bundledByLang.forEach((k, v) -> {
                if (k != null && v != null) {
                    bundled.put(k, Collections.unmodifiableMap(new LinkedHashMap<>(v)));
                }
            });
        }
        Map<String, Map<String, Object>> bundledCopy = Collections.unmodifiableMap(bundled);

        String trimmed = language == null ? "" : language.trim().toLowerCase(Locale.ROOT);
        boolean perPlayer = "auto".equals(trimmed);
        String defaultLang;
        if (perPlayer || trimmed.isEmpty()) {
            defaultLang = "en";
        } else {
            String resolved = normalizeCode(trimmed);
            if (resolved == null) {
                if (onUnknown != null) onUnknown.accept(language);
                defaultLang = "en";
            } else if (!"en".equals(resolved) && !bundledCopy.containsKey(resolved)) {
                if (onMissingBundled != null) onMissingBundled.accept(resolved);
                defaultLang = "en";
            } else {
                defaultLang = resolved;
            }
        }

        int matchingEn = 0;
        for (Map.Entry<String, Object> entry : english.entrySet()) {
            String k = entry.getKey();
            if (custom.containsKey(k) && Objects.equals(custom.get(k), entry.getValue())) {
                matchingEn++;
            }
        }
        boolean ignoreUnmodifiedDefaults = !english.isEmpty() && matchingEn * 2 >= english.size();
        return new MessageCatalog(custom, english, bundledCopy, defaultLang, perPlayer, ignoreUnmodifiedDefaults);
    }

    public boolean ignoreUnmodifiedDefaults() {
        return ignoreUnmodifiedDefaults;
    }

    @Override
    public boolean isPerPlayer() {
        return perPlayer;
    }

    @Override
    public String defaultLanguage() {
        return defaultLang;
    }

    @Override
    public String resolveLocale(String rawLocale) {
        if (!perPlayer || rawLocale == null) return defaultLang;
        String normalized = normalizeCode(rawLocale);
        return normalized != null ? normalized : defaultLang;
    }

    @Override
    public String rawOrNull(String key, String rawLocale) {
        String lang = resolveLocale(rawLocale);
        Map<String, Object> langMap = "en".equals(lang) ? null : bundled.get(lang);
        Object customValue = custom.get(key);
        if (customValue instanceof String s) {
            boolean matchesDefault = ignoreUnmodifiedDefaults
                    && langMap != null
                    && Objects.equals(s, english.get(key));
            if (!matchesDefault) return s;
        }
        if (langMap != null && langMap.get(key) instanceof String s) {
            return s;
        }
        if (english.get(key) instanceof String s) {
            return s;
        }
        return null;
    }

    @Override
    public List<String> rawList(String key, String rawLocale) {
        String lang = resolveLocale(rawLocale);
        Map<String, Object> langMap = "en".equals(lang) ? null : bundled.get(lang);
        Object customValue = custom.get(key);
        if (customValue != null) {
            boolean matchesDefault = ignoreUnmodifiedDefaults
                    && langMap != null
                    && Objects.equals(customValue, english.get(key));
            if (!matchesDefault) {
                List<String> parsed = asLines(customValue);
                if (!parsed.isEmpty()) return parsed;
            }
        }
        if (langMap != null) {
            List<String> parsed = asLines(langMap.get(key));
            if (!parsed.isEmpty()) return parsed;
        }
        return asLines(english.get(key));
    }

    @SuppressWarnings("unchecked")
    private static List<String> asLines(Object value) {
        if (value instanceof List<?> list) {
            List<String> out = new ArrayList<>(list.size());
            for (Object item : list) {
                if (item != null) out.add(String.valueOf(item));
            }
            return out;
        }
        if (value instanceof String s) {
            return Arrays.asList(s.stripTrailing().split("\n", -1));
        }
        return List.of();
    }

    /** Human-readable name for a {@code language} setting value. */
    public static String displayLanguageName(Object value, MessageResolver messages, String rawLocale) {
        if (value == null) {
            return messages != null ? messages.format("setup.ui.not-set", "not set", rawLocale, Map.of()) : "not set";
        }
        String raw = String.valueOf(value).trim();
        if (raw.isEmpty()) {
            return messages != null ? messages.format("setup.ui.not-set", "not set", rawLocale, Map.of()) : "not set";
        }
        if ("auto".equalsIgnoreCase(raw)) {
            return messages != null
                    ? messages.format("setup.steps.language.options.auto", "Player's language", rawLocale, Map.of())
                    : "Player's language";
        }
        String normalized = normalizeCode(raw);
        if (normalized == null) return raw;
        return switch (normalized) {
            case "en" -> "English";
            case "pt_br" -> "Português";
            case "es" -> "Español";
            case "de" -> "Deutsch";
            case "ru" -> "Русский";
            case "pl" -> "Polski";
            default -> raw;
        };
    }
}
