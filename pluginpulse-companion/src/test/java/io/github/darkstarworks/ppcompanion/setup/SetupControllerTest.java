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
}
