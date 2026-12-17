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
import xyz.nexoria.cheatsmp.module.ContractModule.Contract;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

/** The contract board, and each player's own contracts. */
public final class ContractMenu {
    private static final int PER_PAGE = 28;
    private final CheatSMPPlugin plugin;

    public ContractMenu(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private static int slot(int index) {
        return 10 + index + (index / 7) * 2;
    }

    private static String left(long expires) {
        long minutes = Math.max(0, (expires - System.currentTimeMillis()) / 60_000);
        return minutes >= 60 ? minutes / 60 + "h " + minutes % 60 + "m" : minutes + "m";
    }

    private ItemStack icon(Contract k, List<String> lore, String name) {
        if (k.kind.equals("PLAYER") && k.subjectId != null) {
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            if (head.getItemMeta() instanceof SkullMeta meta) {
                meta.setOwningPlayer(Bukkit.getOfflinePlayer(k.subjectId));
                head.setItemMeta(meta);
            }
            return Gui.style(head, name, lore);
        }
        Material egg = Material.matchMaterial(k.subject + "_SPAWN_EGG");
        return Gui.style(new ItemStack(egg == null ? Material.SKELETON_SKULL : egg), name, lore);
    }

    public void open(Player p, boolean mine, int page) {
        List<Contract> list = mine ? plugin.contracts.mine(p.getUniqueId()) : plugin.contracts.board();
        Gui.Page menu = plugin.gui.page(mine ? "My contracts" : "Contracts", 6);
        int pages = Math.max(1, (list.size() + PER_PAGE - 1) / PER_PAGE), current = Math.max(0, Math.min(page, pages - 1));
        menu.set(4, Gui.icon(Material.WRITABLE_BOOK, "<gold><bold>" + (mine ? "Your contracts" : "Contract board"),
                list.size() + " listed", mine ? "Posted by you or taken by you" : "Highest reward first"));
        if (list.isEmpty()) menu.set(22, Gui.icon(Material.BARRIER, "<gray>Nothing here", mine ? "Post one with /contract post" : "Be the first to post one"));
        for (int i = 0; i < PER_PAGE && current * PER_PAGE + i < list.size(); i++) {
            Contract k = list.get(current * PER_PAGE + i);
            boolean poster = k.poster.equals(p.getUniqueId()), hunter = p.getUniqueId().equals(k.hunter);
            List<String> lore = new ArrayList<>();
            lore.add("Reward <green>$" + Board.MONEY.format(k.reward));
            lore.add("Task <white>" + xyz.nexoria.cheatsmp.module.ContractModule.describe(k));
            lore.add("Posted by <white>" + k.posterName);
            lore.add("Time left <white>" + left(k.expires));
            if (k.open()) lore.add("<green>Open");
            else lore.add("<yellow>Taken by <white>" + k.hunterName + " <gray>(" + k.progress + "/" + k.amount + ")");
            lore.add("");
            if (hunter) lore.add("<red>▸ Right-click to give it up");
            else if (poster) lore.add(k.progress > 0 ? "<gray>Already started, it cannot be cancelled" : "<red>▸ Right-click to cancel and get your reward back");
            else if (k.open()) lore.add("<yellow>▸ Click to accept");
            menu.button(slot(i), icon(k, lore, "<gold>" + k.subject.replace('_', ' ') + " <dark_gray>#" + k.id), c -> {
                if (hunter && c.isRightClick()) plugin.contracts.abandon(p);
                else if (poster && c.isRightClick()) plugin.contracts.cancel(p, k.id);
                else if (!poster && !hunter && k.open()) plugin.contracts.accept(p, k.id);
                else return;
                Bukkit.getScheduler().runTaskLater(plugin, () -> open(p, mine, current), 10L);
            });
        }
        if (current > 0) menu.button(45, Gui.previous(), c -> open(p, mine, current - 1));
        menu.button(47, Gui.icon(mine ? Material.WRITABLE_BOOK : Material.PLAYER_HEAD, mine ? "<yellow>Contract board" : "<yellow>My contracts", "Click to switch"), c -> open(p, !mine, 0));
        menu.button(48, Gui.icon(Material.ANVIL, "<green>Post a contract", "Reward is held until it ends", "<yellow>▸ Click, then finish the command"), c -> {
            p.closeInventory();
            p.sendMessage(Text.mini("<gray>Click to start: <yellow>/contract post player <name> 1 5000 24")
                    .clickEvent(ClickEvent.suggestCommand("/" + CommandNames.label("contract") + " post player ")));
            p.sendMessage(Text.mini("<gray>Or a mob: <yellow>/contract post mob zombie 50 3000 24")
                    .clickEvent(ClickEvent.suggestCommand("/" + CommandNames.label("contract") + " post mob ")));
        });
        menu.button(49, Gui.back(), c -> plugin.hub.main(p));
        if (current + 1 < pages) menu.button(53, Gui.next(), c -> open(p, mine, current + 1));
        plugin.gui.show(p, menu);
    }
}
