package io.github.darkstarworks.pluginpulse.i18n;

import io.github.darkstarworks.pluginpulse.UpdateInfo;
import io.github.darkstarworks.pluginpulse.notify.NoticeTemplates;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageCatalogTest {

    @Test
    void normalizeCodeHandlesRegionalAndUnknownLocales() {
        assertEquals("en", MessageCatalog.normalizeCode("en"));
        assertEquals("en", MessageCatalog.normalizeCode("en_US"));
        assertEquals("en", MessageCatalog.normalizeCode("en-GB"));
        assertEquals("pt_br", MessageCatalog.normalizeCode("pt_BR"));
        assertEquals("pt_br", MessageCatalog.normalizeCode("pt-PT"));
        assertEquals("pt_br", MessageCatalog.normalizeCode("pt"));
        assertEquals("de", MessageCatalog.normalizeCode("de_AT"));
        assertEquals("es", MessageCatalog.normalizeCode("es_MX"));
        assertEquals("ru", MessageCatalog.normalizeCode("ru_RU"));
        assertEquals("pl", MessageCatalog.normalizeCode("pl_PL"));
        assertNull(MessageCatalog.normalizeCode("fr_FR"));
        assertNull(MessageCatalog.normalizeCode("   "));
        assertNull(MessageCatalog.normalizeCode(null));
    }

    @Test
    void commentedOverrideTemplateCommentsEveryActiveLine() {
        String raw = "# Header\n\ncommands:\n  reloaded: \"Done\"\n";
        String commented = MessageCatalog.commentedOverrideTemplate(raw);
        assertEquals("# Header\n\n# commands:\n#   reloaded: \"Done\"\n", commented);
    }

    @Test
    void overridePrecedenceAndUnmodifiedDefaultFallback() {
        Map<String, Object> en = Map.of(
                "a", "Hello",
                "b", "World",
                "c", "Bye",
                "d", "Thanks"
        );
        Map<String, Object> de = Map.of(
                "a", "Hallo",
                "b", "Welt",
                "c", "Tschuss",
                "d", "Danke"
        );

        // Single explicit override matching English still wins (1 * 2 < 4).
        MessageCatalog singleOverride = MessageCatalog.build(
                Map.of("a", "Hello"), en, Map.of("de", de), "de", null, null);
        assertFalse(singleOverride.ignoreUnmodifiedDefaults());
        assertEquals("Hello", singleOverride.rawOrNull("a", null));
        assertEquals("Welt", singleOverride.rawOrNull("b", null));

        // Legacy full English copy with one edited line: untouched lines fall through.
        MessageCatalog legacyCopy = MessageCatalog.build(
                Map.of("a", "Hello", "b", "World", "c", "Custom Bye", "d", "Thanks"),
                en, Map.of("de", de), "de", null, null);
        assertTrue(legacyCopy.ignoreUnmodifiedDefaults());
        assertEquals("Hallo", legacyCopy.rawOrNull("a", null));
        assertEquals("Welt", legacyCopy.rawOrNull("b", null));
        assertEquals("Custom Bye", legacyCopy.rawOrNull("c", null));
    }

    @Test
    void autoModeSelectsPerPlayerLocaleAndKeepsConsoleEnglish() {
        Map<String, Object> en = Map.of("greeting", "Hello");
        Map<String, Object> de = Map.of("greeting", "Hallo");
        Map<String, Object> pt = Map.of("greeting", "Ola");
        MessageCatalog catalog = MessageCatalog.build(
                Map.of(), en, Map.of("de", de, "pt_br", pt), "auto", null, null);

        assertTrue(catalog.isPerPlayer());
        assertEquals("Hallo", catalog.rawOrNull("greeting", "de_DE"));
        assertEquals("Ola", catalog.rawOrNull("greeting", "pt_BR"));
        assertEquals("Hello", catalog.rawOrNull("greeting", "fr_FR"));
        assertEquals("Hello", catalog.rawOrNull("greeting", null));
    }

    @Test
    void placeholderReplacementIsSinglePassAndRegexSafe() {
        String out = MessageResolver.replacePlaceholders(
                "A={a}, B={b}, Missing={c}",
                Map.of("a", "{b} $1 \\path", "b", "SAFE"));
        assertEquals("A={b} $1 \\path, B=SAFE, Missing={c}", out);
    }

    @Test
    void noticeTemplatesLocalizesAndStripsTranslatedInstallButton() {
        Map<String, Object> en = Map.of();
        Map<String, Object> de = Map.of(
                "notices.player", "<prefix> <gray>Alt: <current>, Neu: <latest>.",
                "notices.download-button", " <click:run_command:'<download_cmd>'><green>[Laden]</green></click>",
                "notices.ignore-button", " <click:run_command:'<ignore_cmd>'><gray>[Ignorieren]</gray></click>",
                "notices.staged-reload", "<prefix> <green>Update <latest> geladen.</green> <click:run_command:'<apply_cmd>'><aqua>[Jetzt installieren]</aqua></click>",
                "notices.plain-staged-apply-hint", " Starte '{command}' zum Installieren."
        );
        MessageCatalog catalog = MessageCatalog.build(Map.of(), en, Map.of("de", de), "auto", null, null);
        NoticeTemplates templates = new NoticeTemplates(
                "<gold>[Demo]</gold>",
                null,
                Map.of(),
                Map.of(),
                catalog,
                new NoticeTemplates.CommandActions("/pluginpulse download Demo", "/pluginpulse ignore Demo <latest>", "/pluginpulse apply Demo"));

        UpdateInfo withDownload = new UpdateInfo("2.0", "", "https://example.com/a.jar", "a.jar",
                Map.of(), -1, true, "https://example.com", 0L);
        String deNotice = templates.playerNotice("1.0", withDownload, "de_DE");
        assertTrue(deNotice.contains("Alt: 1.0, Neu: 2.0."));
        assertTrue(deNotice.contains("/pluginpulse download Demo"));
        assertTrue(deNotice.contains("/pluginpulse ignore Demo 2.0"));

        UpdateInfo checkOnly = new UpdateInfo("2.0", "", null, null,
                Map.of(), -1, true, "https://example.com", 0L);
        String checkOnlyNotice = templates.playerNotice("1.0", checkOnly, "de_DE");
        assertFalse(checkOnlyNotice.contains("/pluginpulse download Demo"));
        assertTrue(checkOnlyNotice.contains("/pluginpulse ignore Demo 2.0"));

        String plainDe = templates.plainStaged(withDownload, true, "de_DE");
        assertEquals("[Demo] Update 2.0 geladen. Starte '/pluginpulse apply Demo' zum Installieren.", plainDe);

        String plainConsole = templates.plainStagedConsole(withDownload, true);
        assertEquals("[Demo] Update 2.0 downloaded. Run '/pluginpulse apply Demo' to install it now.", plainConsole);
    }

    @Test
    void stripTagsKeepsUnknownTokensLikePluginAndVersion() {
        assertEquals("Usage: /pluginpulse ignore <plugin> <version>",
                NoticeTemplates.stripTags("<red>Usage: /pluginpulse ignore <plugin> <version>"));
    }

    @Test
    void flattenPreservesListsAndStrings() {
        Map<String, Object> flat = MessageCatalog.flatten(Map.of(
                "top", "value",
                "nested", Map.of("lines", List.of("one", "two"), "num", 42)
        ));
        assertEquals("value", flat.get("top"));
        assertEquals(List.of("one", "two"), flat.get("nested.lines"));
        assertEquals("42", flat.get("nested.num"));
    }
}
