package io.github.darkstarworks.pluginpulse.i18n;

import io.github.darkstarworks.pluginpulse.notify.NoticeTemplates;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Looks up localized message templates and formats {@code {placeholder}} tokens
 * in a single pass so replacement values never trigger secondary substitutions.
 */
public interface MessageResolver {

    Pattern PLACEHOLDER = Pattern.compile("\\{([a-zA-Z0-9_-]+)}");

    /** Raw template for {@code key} in {@code rawLocale}, or {@code null} if missing. */
    String rawOrNull(String key, String rawLocale);

    /** Raw list template for {@code key} in {@code rawLocale}, or an empty list if missing. */
    List<String> rawList(String key, String rawLocale);

    /** Effective normalized language code for {@code rawLocale}. */
    String resolveLocale(String rawLocale);

    /** True when {@code language: auto} selects a language per player. */
    boolean isPerPlayer();

    /** Configured default language code (never {@code auto}). */
    String defaultLanguage();

    default String format(String key, String fallback, String rawLocale, Map<String, String> args) {
        String template = rawOrNull(key, rawLocale);
        if (template == null) template = fallback;
        if (template == null) return key;
        return replacePlaceholders(template, args);
    }

    /**
     * Format a template for rich MiniMessage output: {@code rawArgs} values are
     * passed through {@code escaper}, while {@code trustedArgs} are already
     * formatted safe strings (such as {@code {hint}}, {@code {notice}}, {@code {status}}).
     */
    default String formatEscaped(String key, String fallback, String rawLocale,
                                 Map<String, String> rawArgs, Map<String, String> trustedArgs,
                                 UnaryOperator<String> escaper) {
        String template = rawOrNull(key, rawLocale);
        if (template == null) template = fallback;
        if (template == null) return key;
        Map<String, String> merged = new LinkedHashMap<>();
        if (rawArgs != null) {
            rawArgs.forEach((k, v) -> merged.put(k, escaper.apply(v == null ? "" : v)));
        }
        if (trustedArgs != null) {
            trustedArgs.forEach((k, v) -> merged.put(k, v == null ? "" : v));
        }
        return replacePlaceholders(template, merged);
    }

    /**
     * Format a template for plain-text output: MiniMessage tags in the template
     * are stripped first, then {@code rawArgs} are sanitized with
     * {@link NoticeTemplates#safePlain(String)} and {@code trustedArgs} inserted
     * verbatim (preserving tokens like {@code <plugin>} and {@code <version>}).
     */
    default String formatPlain(String key, String fallback, String rawLocale,
                               Map<String, String> rawArgs, Map<String, String> trustedArgs,
                               UnaryOperator<String> tagStripper) {
        String template = rawOrNull(key, rawLocale);
        if (template == null) template = fallback;
        if (template == null) return key;
        String stripped = tagStripper.apply(template);
        Map<String, String> merged = new LinkedHashMap<>();
        if (rawArgs != null) {
            rawArgs.forEach((k, v) -> merged.put(k, NoticeTemplates.safePlain(v)));
        }
        if (trustedArgs != null) {
            trustedArgs.forEach((k, v) -> merged.put(k, v == null ? "" : v));
        }
        return replacePlaceholders(stripped, merged);
    }

    static String replacePlaceholders(String template, Map<String, String> args) {
        if (template == null || args == null || args.isEmpty()) return template;
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder(template.length());
        while (matcher.find()) {
            String name = matcher.group(1);
            String replacement = args.get(name);
            if (replacement != null) {
                matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
            } else {
                matcher.appendReplacement(out, Matcher.quoteReplacement(matcher.group(0)));
            }
        }
        matcher.appendTail(out);
        return out.toString();
    }
}
