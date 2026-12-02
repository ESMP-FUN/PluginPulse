package io.github.darkstarworks.ppcompanion.setup;

import org.bukkit.entity.Player;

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
        send(player, "<dark_aqua><st>               </st> <gold>PluginPulse setup <gray>(" + n + "/"
                + controller.stepCount() + ")</gray></gold> <dark_aqua><st>               </st>");
        send(player, "<yellow><bold>" + title(step) + "</bold>");
        for (String line : texts.lines(step.descKey())) send(player, "<gray>" + line);
        send(player, currentLine(step));

        StringBuilder answers = new StringBuilder();
        if (step instanceof SetupStep.Toggle) {
            answers.append(link("enable " + n, "<green>[Turn on]", "Turn this on"))
                    .append(" ").append(link("disable " + n, "<red>[Turn off]", "Turn this off"));
        } else if (step instanceof SetupStep.Choice choice) {
            for (SetupStep.ChoiceOption opt : choice.options()) {
                String label = texts.template(opt.labelKey());
                answers.append(link("set " + n + " " + opt.optionId(), "<aqua>[" + (label != null ? label : opt.optionId()) + "]",
                        "Use this")).append(" ");
            }
        }
        send(player, answers.toString().stripTrailing());

        StringBuilder moves = new StringBuilder();
        if (index > 0) moves.append(link("back " + n, "<gray>[Back]", "Back one question")).append("  ");
        moves.append(link("skip " + n, "<gray>[Skip]", "Leave it as it is and go on")).append("  ");
        moves.append(link("pause " + n, "<yellow>[Pause]", "Carry on later with /pluginpulse setup continue")).append("  ");
        moves.append(link("stop", "<red>[Stop]", "End the setup"));
        send(player, moves.toString());
    }

    @Override
    public void complete(Player player) {
        controller.markComplete();
        texts.send(player, "complete");
    }

    public void intro(Player player) {
        texts.send(player, "intro");
    }

    private String title(SetupStep step) {
        String t = texts.template(step.titleKey());
        return t != null ? t : step.configPath();
    }

    private String currentLine(SetupStep step) {
        if (step instanceof SetupStep.Toggle toggle) {
            boolean on = controller.isEnabled(toggle.configPath(), toggle.defaultValue());
            return "<gray>Right now: " + (on ? "<green>On" : "<red>Off");
        }
        return "<gray>Right now: <white>" + controller.currentLabel((SetupStep.Choice) step, texts);
    }

    private static String link(String action, String label, String hover) {
        String command = "/pluginpulse setup " + action;
        if (!Rich.ADVENTURE) return label + " " + command;
        return "<click:run_command:'" + command + "'><hover:show_text:'<gray>" + hover + "'>" + label + "</hover></click>";
    }

    private static void send(Player player, String line) {
        Rich.send(player, line);
    }
}
