package io.github.darkstarworks.pluginpulse.i18n;

import java.util.List;
import java.util.Objects;

/**
 * Thread-safe holder for a live {@link MessageCatalog} that can be swapped on
 * reload or when the setup tour changes the configured language.
 */
public final class MessageStore implements MessageResolver {

    private volatile MessageCatalog current;

    public MessageStore() {
        this(MessageCatalog.empty());
    }

    public MessageStore(MessageCatalog initial) {
        this.current = Objects.requireNonNull(initial, "initial");
    }

    public void update(MessageCatalog next) {
        this.current = Objects.requireNonNull(next, "next");
    }

    public MessageCatalog current() {
        return current;
    }

    @Override
    public String rawOrNull(String key, String rawLocale) {
        return current.rawOrNull(key, rawLocale);
    }

    @Override
    public List<String> rawList(String key, String rawLocale) {
        return current.rawList(key, rawLocale);
    }

    @Override
    public String resolveLocale(String rawLocale) {
        return current.resolveLocale(rawLocale);
    }

    @Override
    public boolean isPerPlayer() {
        return current.isPerPlayer();
    }

    @Override
    public String defaultLanguage() {
        return current.defaultLanguage();
    }
}
