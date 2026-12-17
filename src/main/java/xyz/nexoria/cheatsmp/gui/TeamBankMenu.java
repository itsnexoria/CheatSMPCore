package xyz.nexoria.cheatsmp.gui;

import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.command.CommandNames;
import xyz.nexoria.cheatsmp.module.Board;
import xyz.nexoria.cheatsmp.module.TeamBank;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

/** The team bank: balance, quick deposits and withdrawals, history, and who may withdraw. */
public final class TeamBankMenu {
    private static final int PER_PAGE = 28;
    private final CheatSMPPlugin plugin;

    public TeamBankMenu(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private static int slot(int index) {
        return 10 + index + (index / 7) * 2;
    }

    private static String ago(long at) {
        long s = Math.max(0, (System.currentTimeMillis() - at) / 1000);
        if (s < 60) return s + "s ago";
        if (s < 3600) return s / 60 + "m ago";
        if (s < 86_400) return s / 3600 + "h ago";
        return s / 86_400 + "d ago";
    }

    private void reopen(Runnable open) {
        Bukkit.getScheduler().runTaskLater(plugin, open, 10L);
    }

    public void open(Player p) {
        String team = plugin.teams.of(p.getUniqueId());
        if (team == null || !plugin.enabled("teambank")) { Text.send(plugin, p, "busy"); return; }
        TeamBank bank = plugin.teamBank;
        boolean deposit = bank.canDeposit(p.getUniqueId()), withdraw = bank.canWithdraw(p.getUniqueId()), owner = plugin.teams.isOwner(p.getUniqueId());
        Gui.Page menu = plugin.gui.page("Bank: " + team, 6);
        menu.set(4, Gui.icon(Material.GOLD_INGOT, "<gold><bold>" + team, "Balance <green>$" + Board.MONEY.format(bank.balance(team)),
                "Deposit: <white>" + (deposit ? "you can" : "owner only"), "Withdraw: <white>" + (withdraw ? "you can" : "not allowed")));
        List<Double> presets = plugin.cfg("features").getDoubleList("team-bank.presets");
        for (int i = 0; i < Math.min(7, presets.size()); i++) {
            double amount = presets.get(i);
            if (deposit) {
                menu.button(10 + i, Gui.icon(Material.LIME_DYE, "<green>Deposit $" + Board.MONEY.format(amount), "Into the team bank"),
                        c -> { bank.deposit(p, amount); reopen(() -> open(p)); });
            }
            if (withdraw) {
                menu.button(19 + i, Gui.icon(Material.RED_DYE, "<red>Withdraw $" + Board.MONEY.format(amount), "Out of the team bank"),
                        c -> { bank.withdraw(p, amount); reopen(() -> open(p)); });
            }
        }
        if (!deposit) menu.set(13, Gui.icon(Material.BARRIER, "<gray>Only the owner can deposit"));
        if (!withdraw) menu.set(22, Gui.icon(Material.BARRIER, "<gray>You cannot withdraw", owner ? "" : "Ask the team owner"));
        menu.button(29, Gui.icon(Material.BOOK, "<yellow>History", "Every deposit and withdrawal"), c -> history(p, 0));
        menu.button(31, Gui.icon(Material.WRITABLE_BOOK, "<yellow>Other amount", "Type it in chat, for example 2.5k", "<yellow>▸ Click, then finish the command"), c -> {
            p.closeInventory();
            String base = "/" + CommandNames.label("team") + " bank ";
            if (deposit) p.sendMessage(Text.mini("<gray>Deposit: <yellow>" + base + "deposit <amount>").clickEvent(ClickEvent.suggestCommand(base + "deposit ")));
            if (withdraw) p.sendMessage(Text.mini("<gray>Withdraw: <yellow>" + base + "withdraw <amount>").clickEvent(ClickEvent.suggestCommand(base + "withdraw ")));
        });
        if (owner && bank.usesAllowList()) {
            menu.button(33, Gui.icon(Material.PLAYER_HEAD, "<yellow>Who can withdraw", "Pick the members who may take money out"), c -> permissions(p));
        }
        menu.button(49, Gui.back(), c -> plugin.hub.team(p));
        plugin.gui.show(p, menu);
    }

    public void history(Player p, int page) {
        String team = plugin.teams.of(p.getUniqueId());
        if (team == null) { Text.send(plugin, p, "busy"); return; }
        plugin.teamBank.history(team, list -> {
            if (!p.isOnline()) return;
            Gui.Page menu = plugin.gui.page("Bank history: " + team, 6);
            int pages = Math.max(1, (list.size() + PER_PAGE - 1) / PER_PAGE), current = Math.max(0, Math.min(page, pages - 1));
            menu.set(4, Gui.icon(Material.BOOK, "<gold><bold>History", list.size() + " entries, newest first"));
            if (list.isEmpty()) menu.set(22, Gui.icon(Material.BARRIER, "<gray>No deposits or withdrawals yet"));
            for (int i = 0; i < PER_PAGE && current * PER_PAGE + i < list.size(); i++) {
                TeamBank.Entry e = list.get(current * PER_PAGE + i);
                boolean in = e.kind().equals("deposit");
                menu.set(slot(i), Gui.icon(in ? Material.LIME_DYE : Material.RED_DYE, (in ? "<green>+$" : "<red>-$") + Board.MONEY.format(e.amount()),
                        "By <white>" + e.name(), "Balance after <white>$" + Board.MONEY.format(e.balance()), "<dark_gray>" + ago(e.at())));
            }
            if (current > 0) menu.button(45, Gui.previous(), c -> history(p, current - 1));
            menu.button(49, Gui.back(), c -> open(p));
            if (current + 1 < pages) menu.button(53, Gui.next(), c -> history(p, current + 1));
            plugin.gui.show(p, menu);
        });
    }

    public void permissions(Player p) {
        String team = plugin.teams.of(p.getUniqueId());
        if (team == null || !plugin.teams.isOwner(p.getUniqueId())) { Text.send(plugin, p, "busy"); return; }
        Gui.Page menu = plugin.gui.page("Who can withdraw", 6);
        menu.set(4, Gui.icon(Material.GOLD_INGOT, "<gold><bold>Withdraw access", "You can always withdraw", "Click a member to switch their access"));
        List<String> names = plugin.teams.memberNames(team).stream().filter(n -> !n.equals(p.getName())).toList();
        if (names.isEmpty()) menu.set(22, Gui.icon(Material.BARRIER, "<gray>No other members"));
        for (int i = 0; i < Math.min(PER_PAGE, names.size()); i++) {
            String name = names.get(i);
            var offline = Bukkit.getOfflinePlayer(name);
            boolean can = plugin.teamBank.isAllowed(team, offline.getUniqueId());
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            if (head.getItemMeta() instanceof SkullMeta meta) {
                meta.setOwningPlayer(offline);
                head.setItemMeta(meta);
            }
            menu.button(slot(i), Gui.style(head, (can ? "<green>" : "<gray>") + name, List.of(can ? "Can withdraw" : "Cannot withdraw", "", "<yellow>▸ Click to switch")),
                    c -> { plugin.teamBank.toggleAllowed(p, name); reopen(() -> permissions(p)); });
        }
        menu.button(49, Gui.back(), c -> open(p));
        plugin.gui.show(p, menu);
    }
}
