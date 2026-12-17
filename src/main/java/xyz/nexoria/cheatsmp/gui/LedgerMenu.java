package xyz.nexoria.cheatsmp.gui;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.module.Board;
import xyz.nexoria.cheatsmp.module.Ledger;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

/** Transaction history: the player's own, or any player's for staff. Filter cycles through sources. */
public final class LedgerMenu {
    private static final List<String> TYPES = Arrays.asList(null, "shop", "order", "bounty", "wager", "kill", "event", "quest", "teleport", "contract", "challenge", "tournaments");
    private static final int PER_PAGE = 28;
    private final CheatSMPPlugin plugin;

    public LedgerMenu(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private static Material icon(String type) {
        return switch (type) {
            case "shop" -> Material.EMERALD;
            case "order" -> Material.CHEST;
            case "bounty" -> Material.GOLDEN_SWORD;
            case "wager" -> Material.GOLD_INGOT;
            case "kill" -> Material.IRON_SWORD;
            case "event" -> Material.DRAGON_HEAD;
            case "quest" -> Material.BOOK;
            case "teleport" -> Material.ENDER_PEARL;
            case "daily", "reward", "achievement" -> Material.EXPERIENCE_BOTTLE;
            default -> Material.PAPER;
        };
    }

    private static String ago(long at) {
        long s = Math.max(0, (System.currentTimeMillis() - at) / 1000);
        if (s < 60) return s + "s ago";
        if (s < 3600) return s / 60 + "m ago";
        if (s < 86_400) return s / 3600 + "h ago";
        return s / 86_400 + "d ago";
    }

    private static int slot(int index) {
        return 10 + index + (index / 7) * 2;
    }

    public void open(Player viewer, UUID target, String name, int filter, int page, Runnable back) {
        String type = TYPES.get(filter);
        plugin.ledger.recent(target, type, 200, list -> {
            if (!viewer.isOnline()) return;
            Gui.Page menu = plugin.gui.page("Transactions: " + name, 6);
            int pages = Math.max(1, (list.size() + PER_PAGE - 1) / PER_PAGE), current = Math.max(0, Math.min(page, pages - 1));
            double net = 0;
            for (Ledger.Tx t : list) net += t.amount();
            menu.set(4, Gui.icon(Material.PAPER, "<gold><bold>" + name, "Showing <white>" + list.size() + "<gray> latest changes",
                    "Net <white>" + (net >= 0 ? "+" : "-") + "$" + Board.MONEY.format(Math.abs(net))));
            if (list.isEmpty()) menu.set(22, Gui.icon(Material.BARRIER, "<gray>Nothing here yet"));
            for (int i = 0; i < PER_PAGE && current * PER_PAGE + i < list.size(); i++) {
                Ledger.Tx t = list.get(current * PER_PAGE + i);
                boolean in = t.amount() > 0;
                List<String> lore = new ArrayList<>();
                lore.add("Source <white>" + t.type());
                if (!t.item().isEmpty()) lore.add("Item <white>" + t.qty() + "x " + t.item().toLowerCase(Locale.ROOT).replace('_', ' '));
                lore.add("<dark_gray>" + ago(t.at()));
                menu.set(slot(i), Gui.icon(icon(t.type()), (in ? "<green>+$" : "<red>-$") + Board.MONEY.format(Math.abs(t.amount())), lore.toArray(String[]::new)));
            }
            if (current > 0) menu.button(45, Gui.previous(), c -> open(viewer, target, name, filter, current - 1, back));
            menu.button(48, Gui.icon(Material.HOPPER, "<yellow>Filter: <white>" + (type == null ? "all" : type), "Click for the next source"),
                    c -> open(viewer, target, name, (filter + 1) % TYPES.size(), 0, back));
            menu.button(49, Gui.back(), c -> back.run());
            menu.set(50, Gui.icon(Material.CLOCK, "<gray>Page <white>" + (current + 1) + "<gray>/<white>" + pages));
            if (current + 1 < pages) menu.button(53, Gui.next(), c -> open(viewer, target, name, filter, current + 1, back));
            plugin.gui.show(viewer, menu);
        });
    }

    /** A player's own history. */
    public void open(Player p) {
        if (!plugin.enabled("ledger")) { Text.send(plugin, p, "module-disabled"); return; }
        open(p, p.getUniqueId(), p.getName(), 0, 0, () -> plugin.hub.main(p));
    }
}
