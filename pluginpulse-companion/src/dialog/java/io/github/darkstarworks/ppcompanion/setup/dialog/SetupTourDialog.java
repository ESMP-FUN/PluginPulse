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
        body.add(text(step.titleKey()).color(NamedTextColor.YELLOW).decorate(TextDecoration.BOLD));
        body.addAll(lines(step.descKey()));
        body.add(currentLine(step));

        show(player, Component.text("PluginPulse setup (" + (index + 1) + "/" + controller.stepCount() + ")",
                NamedTextColor.AQUA), body, actions(player, step, index));
    }

    @Override
    public void complete(Player player) {
        controller.markComplete();
        DialogBase base = base(Component.text("Setup complete", NamedTextColor.GREEN), lines("complete"));
        ActionButton done = button(player, Component.text("Done", NamedTextColor.GREEN), () -> { });
        player.showDialog(Dialog.create(b -> b.empty().base(base).type(DialogType.notice(done))));
    }

    private Component text(String key) {
        String t = texts.template(key);
        return mm.deserialize(t != null ? t : key);
    }

    private List<Component> lines(String key) {
        return texts.lines(key).stream().filter(l -> !l.isBlank()).map(l -> mm.deserialize("<gray>" + l)).toList();
    }

    private Component currentLine(SetupStep step) {
        Component label;
        if (step instanceof SetupStep.Toggle toggle) {
            boolean on = controller.isEnabled(toggle.configPath(), toggle.defaultValue());
            label = on ? Component.text("On", NamedTextColor.GREEN) : Component.text("Off", NamedTextColor.RED);
        } else {
            label = Component.text(controller.currentLabel((SetupStep.Choice) step, texts), NamedTextColor.WHITE);
        }
        return Component.text("Right now: ", NamedTextColor.GRAY).append(label);
    }

    private List<Action> actions(Player player, SetupStep step, int index) {
        List<Action> list = new ArrayList<>();
        if (step instanceof SetupStep.Toggle toggle) {
            list.add(new Action(Component.text("Turn on", NamedTextColor.GREEN), () -> {
                controller.apply(toggle.configPath(), true);
                next(player);
            }));
            list.add(new Action(Component.text("Turn off", NamedTextColor.RED), () -> {
                controller.apply(toggle.configPath(), false);
                next(player);
            }));
        } else if (step instanceof SetupStep.Choice choice) {
            for (SetupStep.ChoiceOption opt : choice.options()) {
                list.add(new Action(text(opt.labelKey()).color(NamedTextColor.AQUA), () -> {
                    controller.apply(choice.configPath(), opt.value());
                    next(player);
                }));
            }
        }
        if (index > 0) {
            list.add(new Action(Component.text("Back", NamedTextColor.GRAY),
                    () -> render(player, controller.back(player.getUniqueId()))));
        }
        list.add(new Action(Component.text("Skip", NamedTextColor.GRAY), () -> next(player)));
        list.add(new Action(Component.text("Pause", NamedTextColor.YELLOW), () -> {
            controller.pause(player.getUniqueId());
            texts.send(player, "paused");
        }));
        list.add(new Action(Component.text("Stop", NamedTextColor.RED), () -> {
            controller.stop(player.getUniqueId());
            texts.send(player, "stopped");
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
