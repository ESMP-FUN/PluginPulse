package io.github.darkstarworks.ppcompanion.setup;

import org.bukkit.entity.Player;

import java.util.Map;

/**
 * The clickable-chat tour, used where Paper's Dialog API is missing. Each button is a
 * {@code /pluginpulse setup <action> <step>} command with the step counted from 1, so a step
 * renders from its number alone. On Spigot the buttons are spelled out as commands to type.
 */
public final class SetupTourChat implements SetupTour {

    private final SetupTexts texts;
    private final SetupController controller;

    public SetupTourChat(SetupTexts texts, SetupController controller) {
        this.texts = texts;
        this.controller = controller;
    }

    @Override
    public void render(Player player, int index) {
        SetupStep step = controller.stepAt(index);
        if (step == null) {
            complete(player);
            return;
        }
        controller.jumpTo(player.getUniqueId(), index);
        int n = index + 1;
        send(player, texts.format(player, "setup.ui.chat-header",
                Map.of("step", String.valueOf(n), "total", String.valueOf(controller.stepCount()))));
        send(player, "<yellow><bold>" + title(player, step) + "</bold>");
        for (String line : texts.lines(player, step.descKey())) {
            send(player, "<gray>" + line);
        }
        send(player, currentLine(player, step));

        StringBuilder answers = new StringBuilder();
        if (step instanceof SetupStep.Toggle) {
            answers.append(link("enable " + n,
                            "<green>[" + label(player, "setup.ui.turn-on", "Turn on") + "]",
                            label(player, "setup.ui.turn-on-hover", "Turn this on")))
                    .append(" ")
                    .append(link("disable " + n,
                            "<red>[" + label(player, "setup.ui.turn-off", "Turn off") + "]",
                            label(player, "setup.ui.turn-off-hover", "Turn this off")));
        } else if (step instanceof SetupStep.Choice choice) {
            String useHover = label(player, "setup.ui.use-hover", "Use this");
            for (SetupStep.ChoiceOption opt : choice.options()) {
                String optLabel = label(player, opt.labelKey(), opt.optionId());
                answers.append(link("set " + n + " " + opt.optionId(),
                        "<aqua>[" + optLabel + "]", useHover)).append(" ");
            }
        }
        send(player, answers.toString().stripTrailing());

        StringBuilder moves = new StringBuilder();
        if (index > 0) {
            moves.append(link("back " + n,
                    "<gray>[" + label(player, "setup.ui.back", "Back") + "]",
                    label(player, "setup.ui.back-hover", "Back one question"))).append("  ");
        }
        moves.append(link("skip " + n,
                "<gray>[" + label(player, "setup.ui.skip", "Skip") + "]",
                label(player, "setup.ui.skip-hover", "Leave it as it is and go on"))).append("  ");
        moves.append(link("pause " + n,
                "<yellow>[" + label(player, "setup.ui.pause", "Pause") + "]",
                label(player, "setup.ui.pause-hover", "Carry on later with /pluginpulse setup continue"))).append("  ");
        moves.append(link("stop",
                "<red>[" + label(player, "setup.ui.stop", "Stop") + "]",
                label(player, "setup.ui.stop-hover", "End the setup")));
        send(player, moves.toString());
    }

    @Override
    public void complete(Player player) {
        controller.markComplete();
        texts.send(player, "setup.complete");
    }

    public void intro(Player player) {
        texts.send(player, "setup.intro");
    }

    private String title(Player player, SetupStep step) {
        String t = texts.template(player, step.titleKey());
        return t != null ? t : step.configPath();
    }

    private String label(Player player, String key, String fallback) {
        String t = texts.template(player, key);
        return t != null ? t : fallback;
    }

    private String currentLine(Player player, SetupStep step) {
        String prefix = label(player, "setup.ui.currently", "Right now: ");
        if (step instanceof SetupStep.Toggle toggle) {
            boolean on = controller.isEnabled(toggle.configPath(), toggle.defaultValue());
            String state = on
                    ? "<green>" + label(player, "setup.ui.on", "On")
                    : "<red>" + label(player, "setup.ui.off", "Off");
            return "<gray>" + prefix + state;
        }
        return "<gray>" + prefix + "<white>" + controller.currentLabel((SetupStep.Choice) step, texts, player);
    }

    private static String escapeHover(String text) {
        return text.replace("\\", "\\\\").replace("'", "\\'");
    }

    private static String link(String action, String label, String hover) {
        String command = "/pluginpulse setup " + action;
        if (!Rich.ADVENTURE) return label + " " + command;
        return "<click:run_command:'" + command + "'><hover:show_text:'<gray>" + escapeHover(hover) + "'>" + label + "</hover></click>";
    }

    private static void send(Player player, String line) {
        Rich.send(player, line);
    }
}
