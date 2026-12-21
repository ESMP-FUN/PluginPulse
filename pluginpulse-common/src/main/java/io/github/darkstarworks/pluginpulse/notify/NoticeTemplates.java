package io.github.darkstarworks.pluginpulse.notify;

import io.github.darkstarworks.pluginpulse.UpdateInfo;
import io.github.darkstarworks.pluginpulse.i18n.MessageResolver;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The MiniMessage templates behind every update notice, and their plain-text
 * fallbacks. Placeholders are literal tokens: {@code <prefix>}, {@code <current>},
 * {@code <latest>}, {@code <page>}, {@code <cmdroot>}, {@code <download_cmd>},
 * {@code <ignore_cmd>}, {@code <apply_cmd>}.
 */
public final class NoticeTemplates {

    public static final String KEY_CONSOLE = "console";
    public static final String KEY_PLAYER = "player";
    public static final String KEY_BUTTONS = "buttons";
    public static final String KEY_DOWNLOAD = "download-button";
    public static final String KEY_STAGED_RELOAD = "staged-reload";
    public static final String KEY_STAGED_RESTART = "staged-restart";

    /** Optional command strings placed into clickable buttons and plain hints. */
    public record CommandActions(String downloadCommand, String ignoreCommand, String applyCommand) {
        public static final CommandActions NONE = new CommandActions(null, null, null);
    }

    private static final Map<String, String> DEFAULTS = Map.of(
            KEY_CONSOLE, "<prefix> <green>Update available:</green> <yellow><latest></yellow> <gray>(current: <current>)</gray>",
            KEY_PLAYER, "<prefix> <gray>You are using version <yellow><current></yellow>, "
                    + "latest version is <green><latest></green>."
                    + "<newline><click:open_url:'<page>'><hover:show_text:'<gray>Open the download page'>"
                    + "<aqua>[Download Latest Version]</aqua></hover></click>",
            // In-game background download (needs a command root or action command).
            KEY_DOWNLOAD, " <click:run_command:'<download_cmd>'>"
                    + "<hover:show_text:'<gray>Download it now, in the background'>"
                    + "<green>[Download & Install]</green></hover></click>",
            KEY_BUTTONS, " <click:run_command:'<ignore_cmd>'>"
                    + "<hover:show_text:'<gray>Hide notifications for this version'><gray>[Ignore]</gray></hover></click>",
            // Post-download "ready" notices. RELOAD offers a no-restart install;
            // RESTART is shown when hot reload isn't available/safe.
            KEY_STAGED_RELOAD, "<prefix> <green>Update <latest> downloaded.</green> "
                    + "<click:run_command:'<apply_cmd>'>"
                    + "<hover:show_text:'<gray>Install it now, no restart needed'><aqua>[Install Now]</aqua></hover></click>",
            KEY_STAGED_RESTART, "<prefix> <green>Update <latest> downloaded and staged.</green> "
                    + "<gray>Restart the server to apply it.</gray>"
    );

    private static final Map<String, String> MESSAGE_KEYS = Map.of(
            KEY_PLAYER, "notices.player",
            KEY_DOWNLOAD, "notices.download-button",
            KEY_BUTTONS, "notices.ignore-button",
            KEY_STAGED_RELOAD, "notices.staged-reload",
            KEY_STAGED_RESTART, "notices.staged-restart"
    );

    private static final Pattern CLICK_BLOCK = Pattern.compile("(?is)<click:[^>]*>.*?</click>");
    private static final Pattern HOVER_SINGLE = Pattern.compile("(?i)<hover:show_text:'(?:[^'\\\\]|\\\\.)*'>");
    private static final Pattern HOVER_DOUBLE = Pattern.compile("(?i)<hover:show_text:\"(?:[^\"\\\\]|\\\\.)*\">");
    private static final Pattern MINI_TAG = Pattern.compile(
            "(?i)</?(?:black|dark_blue|dark_green|dark_aqua|dark_red|dark_purple|gold|gray|dark_gray|"
                    + "blue|green|aqua|red|light_purple|yellow|white|bold|b|italic|i|em|underlined|u|"
                    + "strikethrough|st|obfuscated|obf|reset|click|hover|color|colour|c|gradient|rainbow|"
                    + "transition|insert|font|key|lang|selector|score|nbt|pride|shadow|#[0-9a-f]{6})"
                    + "(?::[^<>]*)?>"
                    + "|(?i)</#[0-9a-f]{6}>"
                    + "|(?i)<!(?:bold|b|italic|i|em|underlined|u|strikethrough|st|obfuscated|obf)>"
    );

    private final String prefix;
    private final String commandRoot;
    private final Map<String, String> messagesMap;
    private final Map<String, String> explicitOverrides;
    private final MessageResolver messageResolver;
    private final CommandActions actions;
    /** The host gave its own install-now / download / button notice, which names its own command. */
    private final boolean customStagedReload;
    private final boolean customDownload;
    private final boolean customButtons;

    /**
     * @param platformDefaults replaces built-in defaults for one platform (the
     *                         proxy says "restart the proxy"); host overrides win
     */
    public NoticeTemplates(String prefix, String commandRoot,
                           Map<String, String> platformDefaults, Map<String, String> overrides) {
        this(prefix, commandRoot, platformDefaults, overrides, null, null);
    }

    /**
     * @param messageResolver optional localized message source (players only; console stays English)
     * @param actions         optional explicit commands for download, ignore and apply actions
     */
    public NoticeTemplates(String prefix, String commandRoot,
                           Map<String, String> platformDefaults, Map<String, String> overrides,
                           MessageResolver messageResolver, CommandActions actions) {
        this.prefix = prefix;
        this.commandRoot = commandRoot;
        this.messagesMap = new HashMap<>(DEFAULTS);
        if (platformDefaults != null) this.messagesMap.putAll(platformDefaults);
        this.explicitOverrides = overrides == null ? Map.of() : Map.copyOf(overrides);
        this.messagesMap.putAll(this.explicitOverrides);
        this.messageResolver = messageResolver;
        this.actions = actions == null ? CommandActions.NONE : actions;
        this.customStagedReload = this.explicitOverrides.containsKey(KEY_STAGED_RELOAD);
        this.customDownload = this.explicitOverrides.containsKey(KEY_DOWNLOAD);
        this.customButtons = this.explicitOverrides.containsKey(KEY_BUTTONS);
    }

    public String prefix() {
        return prefix;
    }

    public String commandRoot() {
        return commandRoot;
    }

    public boolean hasCommandRoot() {
        return commandRoot != null && !commandRoot.isBlank();
    }

    private String effectiveDownloadCmd() {
        if (actions.downloadCommand() != null && !actions.downloadCommand().isBlank()) {
            return actions.downloadCommand();
        }
        return hasCommandRoot() ? commandRoot + " update download" : null;
    }

    private String effectiveIgnoreCmd() {
        if (actions.ignoreCommand() != null && !actions.ignoreCommand().isBlank()) {
            return actions.ignoreCommand();
        }
        return hasCommandRoot() ? commandRoot + " update ignore <latest>" : null;
    }

    private String effectiveApplyCmd() {
        if (actions.applyCommand() != null && !actions.applyCommand().isBlank()) {
            return actions.applyCommand();
        }
        return hasCommandRoot() ? commandRoot + " update apply" : null;
    }

    private String resolveTemplate(String key, String locale, boolean useMessages) {
        if (explicitOverrides.containsKey(key)) {
            return explicitOverrides.get(key);
        }
        if (useMessages && messageResolver != null) {
            String msgKey = MESSAGE_KEYS.get(key);
            if (msgKey != null) {
                String localized = messageResolver.rawOrNull(msgKey, locale);
                if (localized != null) return localized;
            }
        }
        return messagesMap.get(key);
    }

    /** Rendered MiniMessage string for {@code key}. */
    public String render(String key, String current, UpdateInfo info) {
        return render(key, current, info, null);
    }

    /** Rendered MiniMessage string for {@code key} in {@code locale}. */
    public String render(String key, String current, UpdateInfo info, String locale) {
        boolean useMessages = !KEY_CONSOLE.equals(key);
        return render(current, info, resolveTemplate(key, locale, useMessages));
    }

    /**
     * The player notice, with the download button (when a direct download URL
     * exists) and ignore button when a command root, action command or host override exists.
     */
    public String playerNotice(String current, UpdateInfo info) {
        return playerNotice(current, info, null);
    }

    /** Localized player notice for {@code locale}. */
    public String playerNotice(String current, UpdateInfo info, String locale) {
        return playerNotice(current, info, locale, true);
    }

    /** Localized player notice for {@code locale}, omitting the download button when {@code allowDownload} is false. */
    public String playerNotice(String current, UpdateInfo info, String locale, boolean allowDownload) {
        String template = resolveTemplate(KEY_PLAYER, locale, true);
        boolean canDownload = allowDownload && info.downloadUrl() != null && !info.downloadUrl().isBlank();
        if (canDownload && (effectiveDownloadCmd() != null || customDownload)) {
            template += resolveTemplate(KEY_DOWNLOAD, locale, true);
        }
        if (effectiveIgnoreCmd() != null || customButtons) {
            template += resolveTemplate(KEY_BUTTONS, locale, true);
        }
        return render(current, info, template);
    }

    /** Key of the post-download notice: the no-restart one only when it can be run. */
    public String stagedKey(boolean canReload) {
        return canReload && (effectiveApplyCmd() != null || customStagedReload) ? KEY_STAGED_RELOAD : KEY_STAGED_RESTART;
    }

    private String render(String current, UpdateInfo info, String template) {
        String downloadCmd = effectiveDownloadCmd();
        String ignoreCmd = effectiveIgnoreCmd();
        String applyCmd = effectiveApplyCmd();
        // Replace command templates first because ignoreCmd may contain <latest>.
        return template
                .replace("<download_cmd>", downloadCmd == null ? "" : downloadCmd)
                .replace("<ignore_cmd>", ignoreCmd == null ? "" : ignoreCmd)
                .replace("<apply_cmd>", applyCmd == null ? "" : applyCmd)
                .replace("<prefix>", prefix)
                .replace("<current>", safeVersion(current))
                .replace("<latest>", safeVersion(info.version()))
                .replace("<page>", safeUrl(pageUrl(info)))
                .replace("<cmdroot>", commandRoot == null ? "" : commandRoot);
    }

    // ==== Plain text ====

    public String plainConsole(String current, UpdateInfo info) {
        return stripTags(prefix) + " Update available: " + safePlain(info.version())
                + " (current: " + safePlain(current) + ")";
    }

    public String plainPlayer(String current, UpdateInfo info) {
        return plainPlayer(current, info, null);
    }

    public String plainPlayer(String current, UpdateInfo info, String locale) {
        return plainPlayer(current, info, locale, true);
    }

    public String plainPlayer(String current, UpdateInfo info, String locale, boolean allowDownload) {
        String page = safeUrl(pageUrl(info));
        String plainPrefix = stripTags(prefix);
        String latest = safePlain(info.version());
        String cur = safePlain(current);
        StringBuilder msg = new StringBuilder();
        if (messageResolver != null) {
            msg.append(messageResolver.formatPlain(
                    "notices.plain-player",
                    "{prefix} Update available: {latest} (current: {current}).",
                    locale,
                    Map.of("prefix", plainPrefix, "latest", latest, "current", cur),
                    Map.of(),
                    NoticeTemplates::stripTags));
        } else {
            msg.append(plainPrefix)
                    .append(" Update available: ").append(latest)
                    .append(" (current: ").append(cur).append(").");
        }
        if (!page.isEmpty()) {
            if (messageResolver != null) {
                msg.append(messageResolver.formatPlain(
                        "notices.plain-page",
                        " Download: {page}",
                        locale,
                        Map.of("page", page),
                        Map.of(),
                        NoticeTemplates::stripTagsRaw));
            } else {
                msg.append(" Download: ").append(page);
            }
        }
        String downloadCmd = effectiveDownloadCmd();
        if (allowDownload && downloadCmd != null && info.downloadUrl() != null && !info.downloadUrl().isBlank()) {
            if (messageResolver != null) {
                msg.append(messageResolver.formatPlain(
                        "notices.plain-download-hint",
                        "  Run '{command}' to install.",
                        locale,
                        Map.of("command", downloadCmd),
                        Map.of(),
                        NoticeTemplates::stripTagsRaw));
            } else {
                msg.append("  Run '").append(downloadCmd).append("' to install.");
            }
        }
        return msg.toString();
    }

    /** Plain-text staged notice for console (always English, naming the command instead of a button). */
    public String plainStagedConsole(UpdateInfo info, boolean canReload) {
        return plainStagedInternal(info, canReload, null, false);
    }

    /** Plain-text staged notice: the [Install Now] button can't be clicked, so name the command. */
    public String plainStaged(UpdateInfo info, boolean canReload) {
        return plainStaged(info, canReload, null);
    }

    /** Localized plain-text staged notice for {@code locale}. */
    public String plainStaged(UpdateInfo info, boolean canReload, String locale) {
        return plainStagedInternal(info, canReload, locale, true);
    }

    private String plainStagedInternal(UpdateInfo info, boolean canReload, String locale, boolean useMessages) {
        String key = stagedKey(canReload);
        String rendered = render("", info, resolveTemplate(key, locale, useMessages));
        String withoutButtons = KEY_STAGED_RELOAD.equals(key)
                ? CLICK_BLOCK.matcher(rendered).replaceAll("")
                : rendered;
        String text = stripTags(withoutButtons).trim();
        String applyCmd = effectiveApplyCmd();
        if (KEY_STAGED_RELOAD.equals(key) && applyCmd != null) {
            if (useMessages && messageResolver != null) {
                text += messageResolver.formatPlain(
                        "notices.plain-staged-apply-hint",
                        " Run '{command}' to install it now.",
                        locale,
                        Map.of("command", applyCmd),
                        Map.of(),
                        NoticeTemplates::stripTagsRaw);
            } else {
                text += " Run '" + applyCmd + "' to install it now.";
            }
        }
        return text;
    }

    public static String pageUrl(UpdateInfo info) {
        return info.releasePageUrl() != null ? info.releasePageUrl()
                : info.downloadUrl() != null ? info.downloadUrl() : "";
    }

    /**
     * Version text goes inside clickable commands, so anything that could close
     * the quote or open a tag is dropped rather than trusted from the source.
     */
    public static String safeVersion(String version) {
        return version == null ? "" : version.replaceAll("[^A-Za-z0-9._+\\-]", "");
    }

    public static String safeUrl(String url) {
        if (url == null) return "";
        String cleaned = url.trim().replaceAll("['<>\\\\\\s\\p{Cntrl}]", "");
        String lower = cleaned.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
            return "";
        }
        return cleaned;
    }

    /** Strip newlines, ANSI escape sequences and control characters from untrusted text. */
    public static String safePlain(String s) {
        if (s == null) return "";
        return s.replaceAll("\\u001B\\[[;\\d]*[A-Za-z]", "")
                .replaceAll("[\\p{Cntrl}]", "");
    }

    /** Drop known MiniMessage tags while preserving surrounding spaces and tokens like {@code <plugin>}. */
    public static String stripTagsRaw(String s) {
        if (s == null) return "";
        String text = s.replace("<newline>", " ").replace("<br>", " ");
        text = HOVER_SINGLE.matcher(text).replaceAll("");
        text = HOVER_DOUBLE.matcher(text).replaceAll("");
        return MINI_TAG.matcher(text).replaceAll("");
    }

    /** Drop known MiniMessage tags for the plain-text fallback while keeping tokens like {@code <plugin>}. */
    public static String stripTags(String s) {
        return stripTagsRaw(s).trim();
    }
}
