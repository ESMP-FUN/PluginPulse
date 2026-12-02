package io.github.darkstarworks.ppcompanion.setup;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SetupCatalogPathsTest {

    private static YamlConfiguration load(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                Objects.requireNonNull(SetupCatalogPathsTest.class.getClassLoader().getResourceAsStream(name)),
                StandardCharsets.UTF_8));
    }

    @Test
    void everyStepNamesARealSettingAndHasText() {
        YamlConfiguration config = load("config.yml");
        YamlConfiguration texts = load(SetupTexts.FILE_NAME);
        for (SetupStep step : SetupCatalog.STEPS) {
            assertTrue(config.contains(step.configPath()), "config.yml has no " + step.configPath());
            assertNotNull(texts.getString(step.titleKey()), "no title for " + step.id());
            assertNotNull(texts.getString(step.descKey()), "no description for " + step.id());
            if (step instanceof SetupStep.Choice choice) {
                for (SetupStep.ChoiceOption opt : choice.options()) {
                    assertNotNull(texts.getString(opt.labelKey()), "no label for " + opt.labelKey());
                }
            }
        }
        assertTrue(config.contains("setup-reminder"));
    }
}
