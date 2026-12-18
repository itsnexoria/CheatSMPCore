package xyz.nexoria.cheatsmp.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.module.Durations;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

/** /pass plus the moderation commands (usable from console). */
public final class ModCommands implements TabExecutor {
    public static final List<String> NAMES = List.of("pass", "mute", "unmute", "warn", "ban", "unban", "history", "staff", "note");
    private final CheatSMPPlugin plugin;

    public ModCommands(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    static String module(String name) {
        return name.equals("pass") ? "battlepass" : "moderation";
    }

    @Override
    public boolean onCommand(@NotNull CommandSender s, @NotNull Command command, @NotNull String label, String[] a) {
        String name = command.getName();
        String node = switch (name) {
            case "pass" -> "cheatsmp.use";
            case "unmute" -> "cheatsmp.admin.mute";
            case "unban" -> "cheatsmp.admin.ban";
            case "staff" -> "cheatsmp.admin.staffgui";
            default -> "cheatsmp.admin." + name;
        };
        if (!s.hasPermission(node)) { Text.send(plugin, s, "no-permission"); return true; }
        if (!plugin.enabled(module(name))) { Text.send(plugin, s, "module-disabled"); return true; }
        switch (name) {
            case "pass" -> {
                if (s instanceof Player p) plugin.pass.open(p); else Text.send(plugin, s, "players-only");
            }
            case "staff" -> {
                if (s instanceof Player p) plugin.staffMenu.open(p, 0); else Text.send(plugin, s, "players-only");
            }
            case "warn" -> {
                if (a.length < 2) usage(s, "/cwarn <player> <reason>");
                else plugin.moderation.punish(s, "warn", a[0], 0, join(a, 1));
            }
            case "mute", "ban" -> {
                long duration = a.length < 3 ? -1 : Durations.parse(a[1]);
                if (duration < 0) usage(s, "/" + CommandNames.label(name) + " <player> <30m|2h|7d|perm> <reason>");
                else plugin.moderation.punish(s, name, a[0], duration, join(a, 2));
            }
            case "unmute", "unban" -> {
                if (a.length == 1) plugin.moderation.lift(s, name.substring(2), a[0]); else usage(s, "/" + CommandNames.label(name) + " <player>");
            }
            case "note" -> plugin.notes.command(s, a);
            case "history" -> {
                if (a.length == 1) plugin.moderation.history(s, a[0]); else usage(s, "/chistory <player>");
            }
            default -> { return false; }
        }
        return true;
    }

    private void usage(CommandSender s, String text) {
        Text.send(plugin, s, "usage", "text", text);
    }

    private static String join(String[] a, int from) {
        return String.join(" ", Arrays.copyOfRange(a, from, a.length));
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender s, @NotNull Command command, @NotNull String label, String[] a) {
        if (a.length == 1) return null;
        return a.length == 2 && (command.getName().equals("mute") || command.getName().equals("ban"))
                ? List.of("30m", "1h", "1d", "7d", "perm") : List.of();
    }
}
