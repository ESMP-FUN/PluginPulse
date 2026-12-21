package io.github.darkstarworks.ppcompanion.setup;

import io.github.darkstarworks.pluginpulse.platform.SchedulerAdapter;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Locale;

/**
 * {@code /pluginpulse setup}, the opt-in settings tour: {@code setup} starts it,
 * {@code setup continue} resumes a paused one. The chat buttons call back with
 * enable|disable|skip|back|pause &lt;step&gt;, set &lt;step&gt; &lt;answer&gt; and stop.
 */
public final class SetupCommand {

    static final String DIALOG_TOUR = "io.github.darkstarworks.ppcompanion.setup.dialog.SetupTourDialog";

    private final SetupController controller;
    private final SetupTexts texts;
    private final SetupTourChat chatTour;
    private final SetupTour dialogTour;

    public SetupCommand(JavaPlugin plugin, SetupController controller, SetupTexts texts, SchedulerAdapter scheduler) {
        this.controller = controller;
        this.texts = texts;
        this.chatTour = new SetupTourChat(texts, controller);
        this.dialogTour = createDialogTour(plugin, scheduler);
    }

    // The Dialog screens are compiled against a newer API and created by name, so the JVM
    // never links them on a server without the Dialog API (before 1.21.7, and Spigot).
    private SetupTour createDialogTour(JavaPlugin plugin, SchedulerAdapter scheduler) {
        try {
            Class.forName("io.papermc.paper.dialog.Dialog");
        } catch (ClassNotFoundException e) {
            return null;
        }
        try {
            return (SetupTour) Class.forName(DIALOG_TOUR)
                    .getConstructor(SetupController.class, SetupTexts.class, SchedulerAdapter.class)
                    .newInstance(controller, texts, scheduler);
        } catch (ReflectiveOperationException | LinkageError e) {
            plugin.getLogger().warning("The setup screens couldn't start (" + e + "), so /pluginpulse setup uses chat.");
            return null;
        }
    }

    /** {@code args} start after the word "setup". */
    public void execute(CommandSender sender, String[] args) {
        if (!sender.hasPermission(SetupReminderService.PERMISSION)) {
            texts.send(sender, "setup.no-permission");
            return;
        }
        if (!(sender instanceof Player player)) {
            texts.send(sender, "setup.player-only");
            return;
        }
        String action = args.length == 0 ? "start" : args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "start" -> {
                controller.start(player.getUniqueId());
                render(player, 0, true);
            }
            case "continue", "resume" -> {
                if (!controller.hasPaused(player.getUniqueId())) {
                    controller.start(player.getUniqueId());
                    render(player, 0, true);
                } else {
                    render(player, controller.resume(player.getUniqueId()), false);
                }
            }
            case "enable", "disable" -> {
                int index = stepArg(player, args);
                if (index < 0) return;
                if (controller.stepAt(index) instanceof SetupStep.Toggle toggle) {
                    controller.apply(toggle.configPath(), "enable".equals(action));
                }
                renderNext(player, index);
            }
            case "set" -> {
                int index = stepArg(player, args);
                if (index < 0) return;
                if (args.length < 3) {
                    texts.send(player, "setup.missing-option");
                    return;
                }
                if (controller.stepAt(index) instanceof SetupStep.Choice choice) {
                    choice.options().stream().filter(o -> o.optionId().equalsIgnoreCase(args[2])).findFirst()
                            .ifPresent(o -> controller.apply(choice.configPath(), o.value()));
                }
                renderNext(player, index);
            }
            case "skip" -> {
                int index = stepArg(player, args);
                if (index >= 0) renderNext(player, index);
            }
            case "back" -> {
                int index = stepArg(player, args);
                if (index >= 0) chatTour.render(player, Math.max(0, index - 1));
            }
            case "pause" -> {
                int index = stepArg(player, args);
                if (index < 0) return;
                controller.jumpTo(player.getUniqueId(), index);
                controller.pause(player.getUniqueId());
                texts.send(player, "setup.paused");
            }
            case "stop" -> {
                controller.stop(player.getUniqueId());
                texts.send(player, "setup.stopped");
            }
            default -> texts.send(player, "setup.usage");
        }
    }

    /** The step from a chat button, counted from 1; -1 (after telling the player) when it is wrong. */
    private int stepArg(Player player, String[] args) {
        int index = -1;
        if (args.length >= 2) {
            try {
                index = Integer.parseInt(args[1]) - 1;
            } catch (NumberFormatException ignored) {
                index = -1;
            }
        }
        if (index < 0 || index >= controller.stepCount()) {
            texts.send(player, "setup.invalid-step");
            return -1;
        }
        return index;
    }

    /** The chat buttons carry on in chat. */
    private void renderNext(Player player, int index) {
        int next = index + 1;
        if (next >= controller.stepCount()) chatTour.complete(player);
        else chatTour.render(player, next);
    }

    private void render(Player player, int index, boolean intro) {
        if (dialogTour != null) {
            dialogTour.render(player, index);
            return;
        }
        if (intro) chatTour.intro(player);
        chatTour.render(player, index);
    }
}
