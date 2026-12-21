package io.github.darkstarworks.pluginpulse.notify;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SafeTextTest {

    @Test
    void versionTextCannotBreakOutOfAClickCommand() {
        assertEquals("2.2.2-mc263", UpdateNotifier.safeVersion("2.2.2-mc263"));
        assertEquals("1.0clickrun_commandopx", UpdateNotifier.safeVersion("1.0'><click:run_command:'/op x'>"));
    }

    @Test
    void plainTextDropsHoverTextWithItsNestedTags() {
        assertEquals("Update 1.0 downloaded. [Install Now]", UpdateNotifier.stripTags(
                "<green>Update 1.0 downloaded.</green> <click:run_command:'/x update apply'>"
                        + "<hover:show_text:'<gray>Install it now, no restart needed'><aqua>[Install Now]</aqua></hover></click>"));
    }

    @Test
    void urlsLoseQuotesAndTags() {
        assertEquals("https://example.com/ab", UpdateNotifier.safeUrl("https://example.com/a'<b>"));
        assertEquals("", UpdateNotifier.safeUrl("javascript:alert(1)"));
        assertEquals("", UpdateNotifier.safeUrl("file:///etc/passwd"));
    }

    @Test
    void plainTextDropsNewlinesAndAnsi() {
        assertEquals("1.0evil", NoticeTemplates.safePlain("1.0\r\n\u001B[31mevil\u001B[0m"));
    }

    @Test
    void downloadButtonOmittedWhenNoDownloadUrl() {
        NoticeTemplates t = new NoticeTemplates("<gold>[P]</gold>", "/p",
                java.util.Map.of(), java.util.Map.of());
        io.github.darkstarworks.pluginpulse.UpdateInfo checkOnly =
                new io.github.darkstarworks.pluginpulse.UpdateInfo(
                        "2.0", "", null, null, java.util.Map.of(), -1, true, "https://example.com");
        String rendered = t.playerNotice("1.0", checkOnly);
        org.junit.jupiter.api.Assertions.assertFalse(rendered.contains("[Download & Install]"), rendered);
        org.junit.jupiter.api.Assertions.assertTrue(rendered.contains("[Ignore]"), rendered);
    }

    @Test
    void stripTagsHandlesEscapedQuotesInHover() {
        assertEquals("Click here", NoticeTemplates.stripTags(
                "<hover:show_text:'it\\'s <green>cool</green>'>Click</hover> "
                        + "<hover:show_text:\"say \\\"hi\\\" <red>now</red>\">here</hover>"));
    }

    @Test
    void downloadButtonAndPlainHintOmittedWhenDisallowed() {
        NoticeTemplates t = new NoticeTemplates("<gold>[P]</gold>", "/p",
                java.util.Map.of(), java.util.Map.of());
        io.github.darkstarworks.pluginpulse.UpdateInfo withDl =
                new io.github.darkstarworks.pluginpulse.UpdateInfo(
                        "2.0", "", "https://example.com/p.jar", "p.jar", java.util.Map.of(), 100, true, "https://example.com");
        String rich = t.playerNotice("1.0", withDl, null, false);
        String plain = t.plainPlayer("1.0", withDl, null, false);
        org.junit.jupiter.api.Assertions.assertFalse(rich.contains("[Download & Install]"), rich);
        org.junit.jupiter.api.Assertions.assertTrue(rich.contains("[Ignore]"), rich);
        org.junit.jupiter.api.Assertions.assertFalse(plain.contains("update download"), plain);
    }
}
