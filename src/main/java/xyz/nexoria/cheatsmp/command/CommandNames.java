package xyz.nexoria.cheatsmp.command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;

import java.util.*;

/**
 * Applies modules.yml and aliases.yml to the server's command map, so a disabled or renamed
 * command hands its name back to whichever other plugin also wants it.
 */
public final class CommandNames {
    private CommandNames() {}

    private static String module(String command) {
        return switch (command) {
            case "cheatsmp", "top" -> "gui";
            case "bounty" -> "bounties";
            case "stats", "leaderboard", "leaderboards" -> "stats";
            case "pvp" -> "protection";
            default -> {
                if (ModCommands.NAMES.contains(command)) yield ModCommands.module(command);
                String module = PlayerCommands.MODULES.get(command);
                yield module != null ? module : ExtraCommands.MODULES.get(command);
            }
        };
    }

    private static List<String> all() {
        List<String> names = new ArrayList<>(List.of("cheatsmp", "bounty", "stats", "leaderboard", "leaderboards", "top", "csm", "pvp", "events"));
        names.addAll(PlayerCommands.NAMES);
        names.addAll(ExtraCommands.NAMES);
        names.addAll(ModCommands.NAMES);
        return names;
    }

    public static void apply(CheatSMPPlugin plugin) {
        var map = Bukkit.getCommandMap();
        Map<String, Command> known = map.getKnownCommands();
        String prefix = plugin.getName().toLowerCase(Locale.ROOT) + ":";

        // drop every name we currently hold
        Set<String> freed = new HashSet<>();
        for (String label : List.copyOf(known.keySet())) {
            if (known.get(label) instanceof PluginCommand c && c.getPlugin() == plugin) {
                known.remove(label);
                freed.add(label);
            }
        }
        for (String name : all()) {
            PluginCommand command = plugin.getCommand(name);
            String module = module(name);
            // csm always stays, or nothing could be turned back on
            if (command == null || (module != null && !plugin.enabled(module))) continue;
            known.put(prefix + name, command);
            List<String> labels = new ArrayList<>(plugin.cfg("aliases").contains(name)
                    ? plugin.cfg("aliases").getStringList(name) : List.of(name));
            if (name.equals("csm") && !labels.contains(name)) labels.add(name);
            for (String raw : labels) {
                String label = raw.toLowerCase(Locale.ROOT).trim();
                if (label.isEmpty() || label.contains(" ") || label.contains(":")) continue;
                freed.add(label);
                Command current = known.get(label);
                // an alias never steals another plugin's primary command; the command's own name does
                if (current == null || label.equals(name)) known.put(label, command);
                else plugin.getLogger().warning("/" + label + " is already used, not added for /" + name);
            }
        }
        // give unclaimed names to other plugins
        for (String label : freed) {
            if (known.containsKey(label) || label.contains(":")) continue;
            List.copyOf(known.keySet()).stream()
                    .filter(key -> key.endsWith(":" + label) && !key.startsWith(prefix))
                    .sorted().findFirst()
                    .ifPresent(key -> known.put(label, known.get(key)));
        }
        Bukkit.getOnlinePlayers().forEach(Player::updateCommands);
    }
}
