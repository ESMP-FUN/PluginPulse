package io.github.darkstarworks.ppcompanion.setup;

import java.util.List;

/**
 * The settings the tour walks through, in order. The plugin list itself is not here: a
 * click-through menu can't tell where each plugin publishes its updates, so the finish screen
 * points to config.yml for that. To add a step, add it here and its text in messages*.yml;
 * SetupCatalogPathsTest checks both exist.
 */
public final class SetupCatalog {

    public static final List<SetupStep> STEPS = List.of(
            new SetupStep.Choice("language", "language", List.of(
                    new SetupStep.ChoiceOption("en", "setup.steps.language.options.en", "en"),
                    new SetupStep.ChoiceOption("pt_br", "setup.steps.language.options.pt_br", "pt_BR"),
                    new SetupStep.ChoiceOption("es", "setup.steps.language.options.es", "es"),
                    new SetupStep.ChoiceOption("de", "setup.steps.language.options.de", "de"),
                    new SetupStep.ChoiceOption("ru", "setup.steps.language.options.ru", "ru"),
                    new SetupStep.ChoiceOption("pl", "setup.steps.language.options.pl", "pl"),
                    new SetupStep.ChoiceOption("auto", "setup.steps.language.options.auto", "auto")
            )),
            new SetupStep.Choice("default-mode", "default-mode", options("default-mode",
                    "notify", "auto-stage", "check-only")),
            new SetupStep.Choice("check-interval", "check-interval-hours", options("check-interval", 1, 3, 6, 12, 24)),
            new SetupStep.Toggle("hold-new-updates", "hold-new-updates", false),
            new SetupStep.Choice("hold-hours", "hold-new-updates-hours", options("hold-hours", 6, 12, 18, 24, 48))
    );

    private SetupCatalog() {
    }

    public static int count() {
        return STEPS.size();
    }

    public static SetupStep stepAt(int index) {
        return index >= 0 && index < STEPS.size() ? STEPS.get(index) : null;
    }

    private static List<SetupStep.ChoiceOption> options(String id, Object... values) {
        return java.util.Arrays.stream(values)
                .map(v -> new SetupStep.ChoiceOption(v.toString(), "setup.steps." + id + ".options." + v, v))
                .toList();
    }
}
