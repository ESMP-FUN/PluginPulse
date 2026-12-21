package io.github.darkstarworks.ppcompanion.setup;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SetupControllerTest {

    @Test
    void changesOnlyTheLineOfThatSetting() {
        List<String> lines = new ArrayList<>(List.of("# How often", "check-interval-hours: 6", "plugins:", "  # example"));
        assertEquals(List.of("# How often", "check-interval-hours: 12", "plugins:", "  # example"),
                SetupController.withValue(lines, "check-interval-hours", 12));
    }

    @Test
    void addsAMissingSettingAtTheEnd() {
        List<String> lines = new ArrayList<>(List.of("plugins:"));
        assertEquals(List.of("plugins:", "", "default-mode: auto-stage"),
                SetupController.withValue(lines, "default-mode", "auto-stage"));
    }

    @Test
    void richStripDropsNestedHoverTags() {
        String raw = "<aqua>[PluginPulse] <gray>Update? <click:run_command:'/pluginpulse setup'>"
                + "<hover:show_text:'<gray>Start setup'><green>[Start]</green></hover></click>";
        assertEquals("[PluginPulse] Update? [Start]", Rich.strip(raw));
    }

    @Test
    void richStripKeepsUsageTokens() {
        assertEquals("Usage: /pluginpulse ignore <plugin> <version>",
                Rich.strip("<red>Usage: /pluginpulse ignore <plugin> <version>"));
    }
}
