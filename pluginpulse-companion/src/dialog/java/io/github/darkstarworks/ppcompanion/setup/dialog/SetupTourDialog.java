package io.github.darkstarworks.ppcompanion.setup.dialog;

import io.github.darkstarworks.pluginpulse.platform.SchedulerAdapter;
import io.github.darkstarworks.ppcompanion.setup.SetupController;
import io.github.darkstarworks.ppcompanion.setup.SetupStep;
import io.github.darkstarworks.ppcompanion.setup.SetupTexts;
import io.github.darkstarworks.ppcompanion.setup.SetupTour;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The tour as Paper Dialog screens, one per step. SetupCommand creates it by name. */
public final class SetupTourDialog implements SetupTour {

    private final SetupController controller;
    private final SetupTexts texts;
    private final SchedulerAdapter scheduler;
    private final MiniMessage mm = MiniMessage.miniMessage();

    private record Action(Component label, Runnable handler) {
    }

    public SetupTourDialog(SetupController controller, SetupTexts texts, SchedulerAdapter scheduler) {
        this.controller = controller;
        this.texts = texts;
        this.scheduler = scheduler;
    }

    @Override
    public void render(Player player, int index) {
        SetupStep step = controller.stepAt(index);
        if (step == null) {
            complete(player);
            return;
        }
        controller.jumpTo(player.getUniqueId(), index);

        List<Component> body = new ArrayList<>();
        body.add(text(player, step.titleKey()).color(NamedTextColor.YELLOW).decorate(TextDecoration.BOLD));
        body.addAll(lines(player, step.descKey(), true));
        body.add(currentLine(player, step));

        String titleText = texts.format(player, "setup.ui.dialog-title",
                Map.of("step", String.valueOf(index + 1), "total", String.valueOf(controller.stepCount())));
        show(player, Component.text(titleText, NamedTextColor.AQUA), body, actions(player, step, index));
    }

    @Override
    public void complete(Player player) {
        controller.markComplete();
        String completeTitle = label(player, "setup.ui.complete-title", "Setup complete");
        String doneLabel = label(player, "setup.ui.done", "Done");
        DialogBase base = base(Component.text(completeTitle, NamedTextColor.GREEN), lines(player, "setup.complete", false));
        ActionButton done = button(player, Component.text(doneLabel, NamedTextColor.GREEN), () -> { });
        player.showDialog(Dialog.create(b -> b.empty().base(base).type(DialogType.notice(done))));
    }

    private Component text(Player player, String key) {
        String t = texts.template(player, key);
        return mm.deserialize(t != null ? t : key);
    }

    private String label(Player player, String key, String fallback) {
        String t = texts.template(player, key);
        return t != null ? t : fallback;
    }

    private List<Component> lines(Player player, String key, boolean prefixGray) {
        return texts.lines(player, key).stream()
                .filter(l -> !l.isBlank())
                .map(l -> mm.deserialize(prefixGray ? "<gray>" + l : l))
                .toList();
    }

    private Component currentLine(Player player, SetupStep step) {
        Component stateLabel;
        if (step instanceof SetupStep.Toggle toggle) {
            boolean on = controller.isEnabled(toggle.configPath(), toggle.defaultValue());
            stateLabel = on
                    ? Component.text(label(player, "setup.ui.on", "On"), NamedTextColor.GREEN)
                    : Component.text(label(player, "setup.ui.off", "Off"), NamedTextColor.RED);
        } else {
            stateLabel = Component.text(controller.currentLabel((SetupStep.Choice) step, texts, player), NamedTextColor.WHITE);
        }
        return Component.text(label(player, "setup.ui.currently", "Right now: "), NamedTextColor.GRAY).append(stateLabel);
    }

    private List<Action> actions(Player player, SetupStep step, int index) {
        List<Action> list = new ArrayList<>();
        if (step instanceof SetupStep.Toggle toggle) {
            list.add(new Action(Component.text(label(player, "setup.ui.turn-on", "Turn on"), NamedTextColor.GREEN), () -> {
                controller.apply(toggle.configPath(), true);
                next(player);
            }));
            list.add(new Action(Component.text(label(player, "setup.ui.turn-off", "Turn off"), NamedTextColor.RED), () -> {
                controller.apply(toggle.configPath(), false);
                next(player);
            }));
        } else if (step instanceof SetupStep.Choice choice) {
            for (SetupStep.ChoiceOption opt : choice.options()) {
                list.add(new Action(text(player, opt.labelKey()).color(NamedTextColor.AQUA), () -> {
                    controller.apply(choice.configPath(), opt.value());
                    next(player);
                }));
            }
        }
        if (index > 0) {
            list.add(new Action(Component.text(label(player, "setup.ui.back", "Back"), NamedTextColor.GRAY),
                    () -> render(player, controller.back(player.getUniqueId()))));
        }
        list.add(new Action(Component.text(label(player, "setup.ui.skip", "Skip"), NamedTextColor.GRAY), () -> next(player)));
        list.add(new Action(Component.text(label(player, "setup.ui.pause", "Pause"), NamedTextColor.YELLOW), () -> {
            controller.pause(player.getUniqueId());
            texts.send(player, "setup.paused");
        }));
        list.add(new Action(Component.text(label(player, "setup.ui.stop", "Stop"), NamedTextColor.RED), () -> {
            controller.stop(player.getUniqueId());
            texts.send(player, "setup.stopped");
        }));
        return list;
    }

    private void next(Player player) {
        int next = controller.advance(player.getUniqueId());
        if (next < 0) complete(player);
        else render(player, next);
    }

    private void show(Player player, Component title, List<Component> body, List<Action> actions) {
        List<ActionButton> buttons = actions.stream().map(a -> button(player, a.label(), a.handler())).toList();
        DialogBase base = base(title, body);
        player.showDialog(Dialog.create(b -> b.empty().base(base).type(DialogType.multiAction(buttons).build())));
    }

    private static DialogBase base(Component title, List<Component> body) {
        return DialogBase.builder(title)
                .canCloseWithEscape(true)
                .body(body.stream().map(c -> (DialogBody) DialogBody.plainMessage(c, 300)).toList())
                .build();
    }

    // The click may arrive off the main thread; settings and screens change on the player's own
    // thread (the main thread on Paper, the player's region on Folia).
    private ActionButton button(Player player, Component label, Runnable handler) {
        return ActionButton.builder(label)
                .action(DialogAction.customClick(
                        (response, audience) -> scheduler.runAtEntity(player, handler),
                        ClickCallback.Options.builder().uses(1).build()))
                .build();
    }
}
