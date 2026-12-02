package io.github.darkstarworks.ppcompanion.setup;

import org.bukkit.command.CommandSender;

/** Sends MiniMessage text on Paper and the same text without its tags on Spigot. */
public final class Rich {

    public static final boolean ADVENTURE = classExists("net.kyori.adventure.text.minimessage.MiniMessage");

    private Rich() {
    }

    public static void send(CommandSender sender, String miniMessage) {
        if (ADVENTURE) {
            AdventureSend.send(sender, miniMessage);
        } else {
            sender.sendMessage(strip(miniMessage));
        }
    }

    static String strip(String s) {
        return s.replaceAll("<[^<>]*>", "");
    }

    private static boolean classExists(String name) {
        try {
            Class.forName(name);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // Only loaded when Adventure is there, so Spigot never links it.
    private static final class AdventureSend {
        static void send(CommandSender sender, String miniMessage) {
            sender.sendMessage(net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().deserialize(miniMessage));
        }
    }
}
