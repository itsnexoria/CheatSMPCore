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
            case "cheatsmp", "menu", "top" -> "gui";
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
        List<String> names = new ArrayList<>(List.of("cheatsmp", "menu", "bounty", "stats", "leaderboard", "leaderboards", "top", "csm", "pvp", "events"));
        names.addAll(PlayerCommands.NAMES);
        names.addAll(ExtraCommands.NAMES);
        names.addAll(ModCommands.NAMES);
        return names;
    }

    /** The name players type by default: a "c" in front, so nothing here ever takes a name from another plugin. */
    public static String label(String name) {
        return name.startsWith("c") ? name : "c" + name;
    }

    /** What aliases.yml listed before the c-labels existed; kept lists of exactly that are treated as empty. */
    private static List<String> legacy(String name) {
        return switch (name) {
            case "leaderboard" -> List.of("leaderboard", "lb");
            case "coinflip" -> List.of("coinflip", "cf");
            case "top" -> List.of("top", "csmtop");
            default -> List.of(name);
        };
    }

    /** A configured command as players would type it: "ban Notch 7d" becomes "cban Notch 7d". */
    public static String display(String command) {
        String text = command.startsWith("/") ? command.substring(1) : command;
        String[] parts = text.split(" ", 2);
        return "/" + (all().contains(parts[0].toLowerCase(Locale.ROOT)) ? label(parts[0].toLowerCase(Locale.ROOT)) : parts[0]) + (parts.length > 1 ? " " + parts[1] : "");
    }

    /**
     * Makes a command written in a config ("/menu", "shop") work whatever the labels are: our own commands
     * become plugin:command, anything else is left alone. The result has no leading slash.
     */
    public static String resolve(String command) {
        String text = command.startsWith("/") ? command.substring(1) : command;
        String first = text.split(" ", 2)[0].toLowerCase(Locale.ROOT);
        return all().contains(first) ? "cheatsmpcore:" + text : text;
    }

    private static final Set<String> VANILLA = Set.of("minecraft", "bukkit", "spigot", "paper");

    private static boolean ours(CheatSMPPlugin plugin, Command c) {
        return c instanceof PluginCommand pc && pc.getPlugin() == plugin;
    }

    /** Server-provided commands (vanilla, Bukkit, Paper) do not count as another plugin's. */
    private static boolean builtIn(Command c) {
        String type = c.getClass().getName();
        return type.startsWith("org.bukkit.") || type.startsWith("io.papermc.") || type.startsWith("net.minecraft.")
                || type.startsWith("org.spigotmc.") || type.startsWith("com.destroystokyo.");
    }

    /** Another plugin's command for this name, found through its own plugin:name entry. */
    private static Command other(CheatSMPPlugin plugin, Map<String, Command> known, String label) {
        return known.entrySet().stream()
                .filter(e -> {
                    int i = e.getKey().indexOf(':');
                    return i > 0 && e.getKey().substring(i + 1).equals(label)
                            && !VANILLA.contains(e.getKey().substring(0, i)) && !ours(plugin, e.getValue());
                })
                .sorted(Map.Entry.comparingByKey())
                .map(Map.Entry::getValue).findFirst().orElse(null);
    }

    public static void apply(CheatSMPPlugin plugin) {
        Map<String, Command> known = Bukkit.getCommandMap().getKnownCommands();
        String prefix = plugin.getName().toLowerCase(Locale.ROOT) + ":";

        // drop every name we currently hold
        Set<String> freed = new HashSet<>();
        for (String label : List.copyOf(known.keySet())) {
            if (ours(plugin, known.get(label))) {
                known.remove(label);
                freed.add(label);
            }
        }
        for (String name : all()) {
            PluginCommand command = plugin.getCommand(name);
            String module = module(name);
            if (command == null || (module != null && !plugin.enabled(module))) continue;
            known.put(prefix + name, command);
            // every command answers to its c-label; aliases.yml adds more names (the old shipped defaults mean "none")
            List<String> labels = new ArrayList<>();
            labels.add(label(name));
            // names listed under plain-names in aliases.yml also work without the c, as long as nobody else uses them
            if (plugin.cfg("aliases").getStringList("plain-names").contains(name)) labels.add(name);
            List<String> extra = plugin.cfg("aliases").getStringList(name);
            if (!extra.equals(legacy(name))) labels.addAll(extra);
            // csm always stays, or nothing could be turned back on
            if (name.equals("csm") && !labels.contains(name) && !labels.contains("!" + name)) labels.add("!" + name);
            for (String raw : labels) {
                String text = raw.toLowerCase(Locale.ROOT).trim();
                boolean force = text.startsWith("!") || name.equals("csm");
                String label = text.startsWith("!") ? text.substring(1).trim() : text;
                if (label.isEmpty() || label.contains(" ") || label.contains(":")) continue;
                freed.add(label);
                Command current = known.get(label);
                boolean used = (current != null && !builtIn(current)) || other(plugin, known, label) != null;
                if (used && !force) {
                    plugin.getLogger().info("/" + label + " belongs to another plugin, so /" + label(name)
                            + " stays at /" + prefix + name + " (write \"!" + label + "\" in aliases.yml to take it over)");
                } else {
                    known.put(label, command);
                }
            }
        }
        // give unclaimed names back to other plugins
        for (String label : freed) {
            if (known.containsKey(label) || label.contains(":")) continue;
            Command theirs = other(plugin, known, label);
            if (theirs != null) known.put(label, theirs);
        }
        sync();
    }

    /** Rebuilds the server's command tree from the map, or players keep the old names. */
    private static void sync() {
        try {
            Bukkit.getServer().getClass().getMethod("syncCommands").invoke(Bukkit.getServer());
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // not a CraftServer; updateCommands below is the best that can be done
        }
        Bukkit.getOnlinePlayers().forEach(Player::updateCommands);
    }
}
