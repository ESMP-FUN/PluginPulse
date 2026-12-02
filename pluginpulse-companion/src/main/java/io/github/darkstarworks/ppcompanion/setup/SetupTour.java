package io.github.darkstarworks.ppcompanion.setup;

import org.bukkit.entity.Player;

/** A way of showing the tour: Paper's Dialog screens or clickable chat. */
public interface SetupTour {

    void render(Player player, int index);

    void complete(Player player);
}
