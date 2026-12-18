package xyz.nexoria.cheatsmp.command;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** /duel, /coinflip, /jackpot, /ally, /quests, /title, /season */
public final class PlayerCommands implements TabExecutor {
    public static final List<String> NAMES = List.of("duel", "coinflip", "jackpot", "ally", "quests", "title", "season");
    static final Map<String, String> MODULES = Map.of("duel", "duels", "coinflip", "gambling", "jackpot", "gambling",
            "ally", "allies", "quests", "quests", "title", "achievements", "season", "seasons");
    private final CheatSMPPlugin plugin;

    public PlayerCommands(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender s, @NotNull Command command, @NotNull String label, String[] a) {
        String name = command.getName(), first = a.length > 0 ? a[0].toLowerCase(Locale.ROOT) : "";
        if (!(s instanceof Player p)) { Text.send(plugin, s, "players-only"); return true; }
        if (!p.hasPermission("cheatsmp.use")) { Text.send(plugin, s, "no-permission"); return true; }
        // cancelling a stake stays possible while gambling is off
        if (!plugin.enabled(MODULES.get(name)) && !first.equals("cancel") && !first.equals("leave")) { Text.send(plugin, s, "module-disabled"); return true; }
        if (a.length == 0 && plugin.enabled("gui") && openMenu(p, name)) return true;
        switch (name) {
            case "duel" -> {
                if (a.length == 2 && first.equals("accept")) {
                    Player other = target(p, a[1]);
                    if (other != null) plugin.duels.accept(p, other);
                } else if (a.length == 2 && first.equals("watch")) {
                    Player other = target(p, a[1]);
                    if (other != null) plugin.duelExtras.watch(p, other);
                } else if (first.equals("leave")) plugin.duelExtras.leave(p);
                else if (a.length == 2 && first.equals("editkit")) plugin.kitEditor.open(p, a[1].toLowerCase(Locale.ROOT));
                else if (first.equals("rematch")) plugin.duels.rematch(p);
                else if (a.length >= 1) {
                    Player other = target(p, a[0]);
                    double wager = a.length > 1 ? number(a[1]) : 0;
                    if (other != null) plugin.duels.challenge(p, other, wager, a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : "");
                } else usage(p, "/cduel <player> [wager] [" + String.join("|", plugin.duelExtras.kits()) + "] | accept | watch <player> | leave | rematch | editkit <kit>");
            }
            case "coinflip" -> {
                if (a.length == 2 && first.equals("accept")) plugin.gamble.accept(p, a[1]);
                else if (first.equals("cancel")) plugin.gamble.cancel(p);
                else if (a.length == 1) plugin.gamble.open(p, number(a[0]));
                else usage(p, "/coinflip <amount> | accept <player> | cancel");
            }
            case "jackpot" -> {
                if (a.length == 2 && first.equals("join")) plugin.gamble.join(p, number(a[1]));
                else plugin.gamble.status(p);
            }
            case "ally" -> {
                if (a.length == 2 && first.equals("accept")) {
                    Player other = target(p, a[1]);
                    if (other != null) plugin.allies.accept(p, other);
                } else if (a.length == 2 && first.equals("remove")) plugin.allies.remove(p, a[1]);
                else if (first.equals("list")) p.sendMessage(Component.text("Allies: " + String.join(", ", plugin.allies.names(p))));
                else if (a.length == 1) {
                    Player other = target(p, a[0]);
                    if (other != null) plugin.allies.request(p, other);
                } else usage(p, "/cally <player> | accept <player> | remove <player> | list");
            }
            case "quests" -> plugin.quests.show(p);
            case "title" -> plugin.achievements.select(p, first);
            case "season" -> plugin.seasons.show(p);
            default -> { return false; }
        }
        return true;
    }

    private boolean openMenu(Player p, String name) {
        switch (name) {
            case "duel" -> plugin.hub.duels(p);
            case "coinflip" -> plugin.hub.coinflip(p);
            case "jackpot" -> plugin.hub.jackpot(p);
            case "ally" -> plugin.hub.allies(p);
            case "quests" -> plugin.hub.quests(p);
            case "title" -> plugin.hub.titles(p);
            default -> { return false; }
        }
        return true;
    }

    private Player target(Player p, String name) {
        Player other = Bukkit.getPlayerExact(name);
        if (other != null && p.canSee(other)) return other;
        Text.send(plugin, p, "unknown-player");
        return null;
    }

    private void usage(Player p, String text) {
        Text.send(plugin, p, "usage", "text", text);
    }

    private static double number(String text) {
        try { return Double.parseDouble(text); }
        catch (NumberFormatException e) { return Double.NaN; }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender s, @NotNull Command command, @NotNull String label, String[] a) {
        if (command.getName().equals("duel") && a.length == 3) return plugin.duelExtras.kits();
        if (a.length != 1) return null;
        List<String> options = switch (command.getName()) {
            case "coinflip" -> List.of("accept", "cancel");
            case "jackpot" -> List.of("join");
            case "duel", "ally" -> null;
            default -> List.of();
        };
        return options == null ? null : options.stream().filter(o -> o.startsWith(a[0].toLowerCase(Locale.ROOT))).toList();
    }
}
