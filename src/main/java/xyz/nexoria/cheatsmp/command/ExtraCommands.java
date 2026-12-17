package xyz.nexoria.cheatsmp.command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.module.FunModule;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

public final class ExtraCommands implements TabExecutor {
    // command -> module
    static final Map<String, String> MODULES = new LinkedHashMap<>();
    static {
        for (String pair : ("shop=shop sell=shop team=teams tc=teams home=homes sethome=homes delhome=homes tpa=tpa tpaccept=tpa tpadeny=tpa "
                + "rtp=rtp vanish=staff freeze=staff report=reports sb=scoreboard killeffect=killeffects track=bounties order=orders recruit=recruit transactions=ledger guide=guide playtime=playtimerewards recap=recap appeal=moderation challenges=challenges contract=contracts tournament=tournaments").split(" ")) {
            String[] p = pair.split("=");
            MODULES.put(p[0], p[1]);
        }
    }
    public static final Set<String> NAMES = MODULES.keySet();
    private final CheatSMPPlugin plugin;

    public ExtraCommands(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender s, @NotNull Command command, @NotNull String label, String[] a) {
        String name = command.getName(), first = a.length > 0 ? a[0].toLowerCase(Locale.ROOT) : "";
        if (!(s instanceof Player p)) { Text.send(plugin, s, "players-only"); return true; }
        boolean staff = name.equals("vanish") || name.equals("freeze");
        if (!p.hasPermission(staff ? "cheatsmp.admin." + name : "cheatsmp.use")) { Text.send(plugin, s, "no-permission"); return true; }
        if (!plugin.enabled(MODULES.get(name))) { Text.send(plugin, s, "module-disabled"); return true; }
        if (a.length == 0 && plugin.enabled("gui") && openMenu(p, name)) return true;
        switch (name) {
            case "shop" -> plugin.shop.open(p);
            case "sell" -> plugin.shop.sell(p, p.getInventory().getItemInMainHand().getType(), Integer.MAX_VALUE);
            case "team" -> plugin.teams.command(p, a);
            case "tc" -> plugin.teams.chat(p, String.join(" ", a));
            case "home" -> {
                var homes = plugin.travel.homeNames(p);
                plugin.travel.home(p, !first.isEmpty() ? first : homes.size() == 1 ? homes.get(0) : "home");
            }
            case "sethome" -> plugin.travel.setHome(p, first.isEmpty() ? "home" : first);
            case "delhome" -> plugin.travel.delHome(p, first.isEmpty() ? "home" : first);
            case "tpa" -> {
                Player other = target(p, first);
                if (other != null) plugin.travel.request(p, other);
            }
            case "tpaccept" -> plugin.travel.answer(p, true);
            case "tpadeny" -> plugin.travel.answer(p, false);
            case "rtp" -> plugin.travel.random(p);
            case "vanish" -> plugin.staff.toggleVanish(p);
            case "freeze" -> {
                Player other = target(p, first);
                if (other != null) plugin.staff.toggleFreeze(p, other);
            }
            case "transactions" -> plugin.ledgerMenu.open(p);
            case "recap" -> plugin.recap.open(p);
            case "challenges" -> plugin.challenges.open(p);
            case "tournament" -> plugin.tournaments.command(p, a);
            case "contract" -> plugin.contracts.command(p, a);
            case "appeal" -> plugin.appeals.submit(p, a);
            case "guide" -> { if (plugin.enabled("gui")) plugin.engagement.guideMenu(p); else plugin.engagement.guide(p); }
            case "playtime" -> plugin.engagement.open(p);
            case "report" -> {
                if (first.equals("status")) { if (plugin.enabled("gui")) plugin.staffTools.myReports(p); else plugin.staff.myReports(p); }
                else if (a.length < 2) Text.send(plugin, p, "usage", "text", "/creport <player> <reason> | /creport status");
                else plugin.staff.report(p, a[0], String.join(" ", Arrays.copyOfRange(a, 1, a.length)));
            }
            case "sb" -> plugin.fun.toggleSidebar(p);
            case "killeffect" -> plugin.fun.effect(p, first);
            case "track" -> {
                Player other = target(p, first);
                if (other != null) plugin.fun.startTracking(p, other);
            }
            case "order" -> {
                if (a.length == 4 && first.equals("create")) {
                    try { plugin.orders.create(p, a[1], Integer.parseInt(a[2]), Double.parseDouble(a[3])); }
                    catch (NumberFormatException e) { Text.send(plugin, p, "busy"); }
                } else if (a.length == 2 && first.equals("fill")) plugin.orders.fill(p, a[1]);
                else if (a.length == 2 && first.equals("claim")) plugin.orders.claim(p, a[1]);
                else if (a.length == 2 && first.equals("cancel")) plugin.orders.cancel(p, a[1]);
                else if (a.length == 2 && first.equals("search")) plugin.orderMenu.open(p, a[1]);
                else if (first.equals("mine")) plugin.orders.list(p, true);
                else plugin.orderMenu.open(p, "");
            }
            case "recruit" -> {
                Player other = target(p, first);
                if (other != null) plugin.recruits.claim(p, other);
            }
            default -> { return false; }
        }
        return true;
    }

    private boolean openMenu(Player p, String name) {
        switch (name) {
            case "team" -> plugin.hub.team(p);
            case "tpa" -> plugin.hub.tpa(p);
            case "killeffect" -> plugin.hub.killEffects(p);
            case "report" -> plugin.hub.report(p);
            case "home" -> {
                if (plugin.travel.homeNames(p).size() == 1) return false;
                plugin.hub.homes(p);
            }
            default -> { return false; }
        }
        return true;
    }

    private Player target(Player p, String name) {
        Player other = name.isEmpty() ? null : Bukkit.getPlayerExact(name);
        if (other != null && p.canSee(other)) return other;
        Text.send(plugin, p, "unknown-player");
        return null;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender s, @NotNull Command command, @NotNull String label, String[] a) {
        List<String> options = switch (command.getName()) {
            case "team" -> a.length == 1 ? List.of("create", "invite", "join", "leave", "kick", "disband", "sethome", "home", "ff", "info", "vault", "level", "top") : null;
            case "killeffect" -> FunModule.EFFECTS;
            case "home", "delhome" -> s instanceof Player p ? plugin.travel.homeNames(p) : List.of();
            case "tpa", "freeze", "track", "report" -> a.length == 1 ? null : List.of();
            case "order" -> a.length == 1 ? List.of("create", "search", "fill", "mine", "claim", "cancel") : null;
            case "recruit" -> null;
            default -> List.of();
        };
        return options == null ? null : options.stream().filter(o -> o.startsWith(a[a.length - 1].toLowerCase(Locale.ROOT))).toList();
    }
}
