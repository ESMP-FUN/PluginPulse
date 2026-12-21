package io.github.darkstarworks.ppcompanion.setup;

import io.github.darkstarworks.pluginpulse.Updater;
import io.github.darkstarworks.pluginpulse.i18n.MessageCatalog;
import io.github.darkstarworks.pluginpulse.i18n.MessageResolver;
import io.github.darkstarworks.pluginpulse.notify.NoticeTemplates;
import org.bukkit.command.CommandSender;

import java.util.List;
import java.util.Map;

/**
 * The tour's wording, backed by the live {@link MessageResolver} so changing the
 * language on step 1 updates the rest of the tour immediately. Lines use
 * MiniMessage; on Spigot they are sent as plain text.
 */
public final class SetupTexts {

    private final MessageResolver messages;

    public SetupTexts(MessageResolver messages) {
        this.messages = messages;
    }

    public String template(CommandSender sender, String key) {
        return messages.rawOrNull(key, Updater.senderLocale(sender));
    }

    public String format(CommandSender sender, String key, Map<String, String> args) {
        String locale = Updater.senderLocale(sender);
        if (Rich.ADVENTURE) {
            return messages.formatEscaped(key, key, locale, args, Map.of(), Rich::escapeTags);
        }
        return messages.formatPlain(key, key, locale, args, Map.of(), NoticeTemplates::stripTags);
    }

    public List<String> lines(CommandSender sender, String key) {
        return messages.rawList(key, Updater.senderLocale(sender));
    }

    public void send(CommandSender sender, String key) {
        List<String> lines = lines(sender, key);
        if (lines.isEmpty()) {
            Rich.send(sender, key);
            return;
        }
        for (String line : lines) {
            Rich.send(sender, line);
        }
    }

    public String displayLanguage(CommandSender sender, Object value) {
        return MessageCatalog.displayLanguageName(value, messages, Updater.senderLocale(sender));
    }
}
