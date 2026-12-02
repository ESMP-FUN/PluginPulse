package docs;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

// A stand-in plugin for the PluginPulse docs pictures. Its one command says which version runs.
public class Stand extends JavaPlugin {
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        sender.sendMessage("§a[" + getName() + "] Version " + getDescription().getVersion() + " is running.");
        return true;
    }
}
