package io.github.darkstarworks.ppcompanion.setup;

import java.util.List;

/**
 * One setting in the {@code /pluginpulse setup} tour. Both renderers read the same catalog; the
 * wording lives in messages.yml under {@code setup.steps.<id>.title} and {@code .desc}.
 */
public sealed interface SetupStep permits SetupStep.Toggle, SetupStep.Choice {

    String id();

    String configPath();

    default String titleKey() {
        return "setup.steps." + id() + ".title";
    }

    default String descKey() {
        return "setup.steps." + id() + ".desc";
    }

    /** A true/false setting: Turn on, Turn off, or skip. */
    record Toggle(String id, String configPath, boolean defaultValue) implements SetupStep {
    }

    /** A pick-one setting. Skip keeps the current value. */
    record Choice(String id, String configPath, List<ChoiceOption> options) implements SetupStep {
    }

    /** One answer of a {@link Choice}; {@code optionId} is what the chat buttons send. */
    record ChoiceOption(String optionId, String labelKey, Object value) {
    }
}
