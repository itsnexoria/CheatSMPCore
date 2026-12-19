package xyz.nexoria.cheatsmp.command;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.PlayerData;
import xyz.nexoria.cheatsmp.module.Board;
import xyz.nexoria.cheatsmp.module.RaidModule;
import xyz.nexoria.cheatsmp.util.Text;

import java.time.Instant;
import java.util.*;
import java.util.stream.Stream;

public final class Commands implements TabExecutor {
    private final CheatSMPPlugin plugin;

    private final WorldCommands world;

    public Commands(CheatSMPPlugin plugin) {
        this.plugin = plugin;
        this.world = new WorldCommands(plugin);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender s, @NotNull Command command, @NotNull String label, String[] a) {
        String name = command.getName();
        if (name.equals("csm")) {
            admin(s, a);
            return true;
        }
        if (!s.hasPermission("cheatsmp.use")) return send(s, "no-permission");
        String module = switch (name) {
            case "cheatsmp", "menu", "top" -> "gui";
            case "bounty" -> "bounties";
            case "stats", "leaderboard", "leaderboards" -> "stats";
            case "pvp" -> "protection";
            default -> null;
        };
        if (module != null && !plugin.enabled(module)) return send(s, "module-disabled");
        switch (name) {
            case "pvp" -> {
                if (s instanceof Player p && a.length == 1 && a[0].equalsIgnoreCase("on")) plugin.protection.end(p);
                else s.sendMessage(Component.text("/cpvp on"));
            }
            case "events" -> {
                if (a.length >= 1 && a[0].equalsIgnoreCase("signup")) {
                    if (s instanceof Player p) plugin.events.signupCommand(p, a.length > 1 ? a[1] : null); else send(s, "players-only");
                } else if (s instanceof Player p && plugin.enabled("gui")) plugin.hub.events(p); else plugin.events.status(s);
            }
            case "cheatsmp", "menu" -> {
                if (s instanceof Player p) plugin.menus.main(p); else send(s, "players-only");
            }
            case "bounty" -> bounty(s, a);
            case "stats" -> {
                if (a.length == 0 && !(s instanceof Player)) return send(s, "players-only");
                String who = a.length > 0 ? a[0] : s.getName();
                if (s instanceof Player p && plugin.enabled("gui")) plugin.statsMenus.stats(p, who); else stats(s, who);
            }
            case "top" -> {
                if (s instanceof Player p) plugin.statsMenus.leaderboards(p); else send(s, "players-only");
            }
            case "leaderboards" -> {
                if (s instanceof Player p) plugin.statsMenus.leaderboards(p); else send(s, "players-only");
            }
            case "leaderboard" -> {
                Board board = a.length > 0 ? Board.parse(a[0]) : null;
                if (board == null) {
                    s.sendMessage(Component.text("Types: " + String.join(", ", boardIds())));
                    return true;
                }
                s.sendMessage(Text.msg(plugin, "leaderboard-title", "type", board.id()));
                int rank = 1;
                for (var e : plugin.stats.top(board)) {
                    s.sendMessage(Text.msg(plugin, "leaderboard-line", "rank", rank++, "player", e.name(), "value", board.format(e.value())));
                }
            }
            default -> { return false; }
        }
        return true;
    }

    private boolean send(CommandSender s, String key) {
        Text.send(plugin, s, key);
        return true;
    }

    private void bounty(CommandSender s, String[] a) {
        String sub = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "" -> {
                if (s instanceof Player p) plugin.menus.bounties(p, 0); else send(s, "bounty-usage");
            }
            case "set" -> {
                if (!(s instanceof Player p)) { send(s, "players-only"); return; }
                if (!s.hasPermission("cheatsmp.bounty.set")) { send(s, "no-permission"); return; }
                if (a.length != 3) { send(s, "bounty-usage"); return; }
                Player target = Bukkit.getPlayerExact(a[1]);
                if (target == null || !p.canSee(target)) { send(s, "unknown-player"); return; }
                try {
                    plugin.bounties.place(p, target, Double.parseDouble(a[2]));
                } catch (NumberFormatException e) {
                    send(s, "bounty-usage");
                }
            }
            case "top", "list" -> {
                var list = plugin.bounties.sorted();
                if (list.isEmpty()) { send(s, "bounty-none"); return; }
                int limit = sub.equals("top") ? 10 : 50;
                for (int i = 0; i < Math.min(limit, list.size()); i++) {
                    s.sendMessage(Text.msg(plugin, "leaderboard-line", "rank", i + 1, "player", list.get(i).name,
                            "value", Board.MONEY.format(list.get(i).total())));
                }
            }
            default -> send(s, "bounty-usage");
        }
    }

    private void stats(CommandSender s, String target) {
        plugin.data.find(target, d -> {
            if (d == null) { send(s, "unknown-player"); return; }
            s.sendMessage(Text.msg(plugin, "stats", "player", d.name, "kills", d.kills, "deaths", d.deaths,
                    "kdr", Board.KDR.format(d.kdr()), "streak", d.streak, "best", d.bestStreak, "mined", d.blocksMined,
                    "raids", d.raids, "playtime", Text.duration(d.playtime), "money", Board.MONEY.format(d.money),
                    "bounty", Board.MONEY.format(plugin.bounties.total(d.uuid))));
        });
    }

    private void admin(CommandSender s, String[] a) {
        if (a.length == 0 && s instanceof Player p && s.hasPermission("cheatsmp.admin.config")) {
            plugin.configMenu.open(p);
            return;
        }
        String sub = a.length == 0 ? "info" : a[0].toLowerCase(Locale.ROOT);
        if (WorldCommands.NODES.containsKey(sub)) {
            if (s.hasPermission("cheatsmp.admin." + WorldCommands.NODES.get(sub))) world.run(s, a);
            else send(s, "no-permission");
            return;
        }
        String node = switch (sub) {
            case "raids" -> "raids";
            case "reload", "info", "debug", "resetstats", "bounty", "lookup" -> sub;
            default -> "info";
        };
        if (!s.hasPermission("cheatsmp.admin." + node)) { send(s, "no-permission"); return; }
        switch (sub) {
            case "reload" -> {
                plugin.loadConfigs();
                CommandNames.apply(plugin);
                plugin.zones.load();
                plugin.stats.refreshLeaderboards();
                send(s, "reloaded");
            }
            case "info" -> s.sendMessage(Component.text("CheatSMPCore " + plugin.getPluginMeta().getVersion()
                    + " | db " + plugin.cfg("database").getString("type") + " | economy " + plugin.hooks.hasEconomy()
                    + " | bounties " + plugin.bounties.sorted().size()));
            case "debug" -> {
                var cfg = plugin.cfg("config");
                cfg.set("debug", !cfg.getBoolean("debug"));
                s.sendMessage(Component.text("Debug: " + cfg.getBoolean("debug")));
            }
            case "resetstats" -> {
                if (a.length < 2) return;
                plugin.data.find(a[1], d -> {
                    if (d == null) { send(s, "unknown-player"); return; }
                    reset(d);
                    plugin.audit(s.getName() + " resetstats " + d.name);
                    send(s, "reset");
                });
            }
            case "bounty" -> {
                if (a.length == 3 && a[1].equalsIgnoreCase("remove")) {
                    plugin.audit(s.getName() + " bounty remove " + a[2]);
                    plugin.bounties.remove(a[2], s);
                }
            }
            case "lookup" -> {
                if (a.length < 2) return;
                stats(s, a[1]);
                Player online = Bukkit.getPlayerExact(a[1]);
                if (online != null) s.sendMessage(Component.text("UUID " + online.getUniqueId() + " | in combat: " + plugin.combat.tagged(online)));
            }
            case "raids" -> {
                if (a.length >= 2 && a[1].equalsIgnoreCase("here") && s instanceof Player p) {
                    var l = p.getLocation();
                    plugin.raids.logsNear(l.getWorld().getName(), l.getBlockX(), l.getBlockZ(), 48, logs -> show(s, logs));
                } else if (a.length >= 2) {
                    plugin.data.find(a[1], d -> {
                        if (d == null) send(s, "unknown-player"); else plugin.raids.logs(d.uuid, logs -> show(s, logs));
                    });
                }
            }
            default -> s.sendMessage(Component.text("/csm reload|info|debug|resetstats <p>|bounty remove <p>|lookup <p>|raids <p|here>"));
        }
    }

    private void reset(PlayerData d) {
        d.kills = d.deaths = d.streak = d.bestStreak = d.raids = d.bountiesClaimed = d.assists = 0;
        d.elo = 1000;
        d.blocksMined = d.survivalBest = 0;
        plugin.data.save(d);
    }

    private void show(CommandSender s, List<RaidModule.Log> logs) {
        if (logs.isEmpty()) s.sendMessage(Component.text("No raid entries."));
        for (var l : logs) {
            s.sendMessage(Component.text(Instant.ofEpochMilli(l.at()).toString().substring(0, 19) + "Z " + l.actor() + " " + l.action()
                    + " " + l.material() + " " + l.world() + " " + l.x() + "," + l.y() + "," + l.z()));
        }
    }

    private static List<String> boardIds() {
        return Arrays.stream(Board.values()).map(Board::id).toList();
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender s, @NotNull Command command, @NotNull String label, String[] a) {
        List<String> options = null;
        if (a.length == 1) {
            options = switch (command.getName()) {
                case "bounty" -> List.of("set", "top", "list");
                case "leaderboard" -> boardIds();
                case "pvp" -> List.of("on");
                case "events" -> a.length == 1 ? List.of("signup") : a.length == 2 && a[0].equalsIgnoreCase("signup") ? plugin.events.ids() : List.of();
                case "leaderboards" -> List.of();
                case "csm" -> s.hasPermission("cheatsmp.admin")
                        ? Stream.concat(Stream.of("reload", "info", "debug", "resetstats", "bounty", "lookup", "raids"), WorldCommands.names().stream()).toList() : List.of();
                case "stats" -> null;
                default -> List.of();
            };
        }
        if (options == null) return null; // player names
        String prefix = a[a.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.startsWith(prefix)).toList();
    }
}
