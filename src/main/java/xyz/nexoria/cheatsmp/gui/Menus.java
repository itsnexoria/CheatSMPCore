package xyz.nexoria.cheatsmp.gui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.jetbrains.annotations.NotNull;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.PlayerData;
import xyz.nexoria.cheatsmp.module.Board;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

public final class Menus implements Listener {
    private static final class Menu implements InventoryHolder {
        final Map<Integer, Runnable> actions = new HashMap<>();
        Inventory inventory;
        @Override public @NotNull Inventory getInventory() { return inventory; }
    }

    private final CheatSMPPlugin plugin;

    public Menus(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private Menu create(String title, int size) {
        Menu menu = new Menu();
        menu.inventory = Bukkit.createInventory(menu, size, Gui.title(plugin, Character.toUpperCase(title.charAt(0)) + title.substring(1)));
        return menu;
    }

    private static ItemStack item(Material material, Component name, List<Component> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(plainStyle(name.colorIfAbsent(net.kyori.adventure.text.format.NamedTextColor.GOLD)));
        meta.lore(lore.stream().map(l -> plainStyle(l.colorIfAbsent(net.kyori.adventure.text.format.NamedTextColor.GRAY))).toList());
        meta.addItemFlags(org.bukkit.inventory.ItemFlag.values());
        stack.setItemMeta(meta);
        return Gui.textured(stack);
    }

    private static Component plainStyle(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private void show(Player p, Menu menu) {
        Gui.frame(plugin, menu.inventory, 0, menu.inventory.getSize());
        p.openInventory(menu.inventory);
    }

    public void main(Player p) {
        plugin.hub.main(p);
    }

    public void bounties(Player p, int page) {
        Menu menu = create("bounties", 54);
        var list = plugin.bounties.sorted();
        for (int i = 0; i < 45 && page * 45 + i < list.size(); i++) {
            var b = list.get(page * 45 + i);
            ItemStack head = item(Material.PLAYER_HEAD, Text.mini("<red><bold>" + b.name), List.of(Text.mini("<gold>$" + Board.MONEY.format(b.total()))));
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(Bukkit.getOfflinePlayer(b.target));
            head.setItemMeta(meta);
            menu.inventory.setItem(i, head);
        }
        if (page > 0) button(menu, 45, Gui.previous(), () -> bounties(p, page - 1));
        button(menu, 49, Gui.back(), () -> main(p));
        if ((page + 1) * 45 < list.size()) button(menu, 53, Gui.next(), () -> bounties(p, page + 1));
        show(p, menu);
    }

    public void boards(Player p) {
        Menu menu = create("leaderboards", 27);
        int slot = 0;
        for (Board board : Board.values()) {
            if (board.isReputation() && !plugin.enabled("reputation")) continue;
            List<Component> lore = new ArrayList<>();
            int rank = 1;
            for (var e : plugin.stats.top(board)) {
                lore.add(Text.msg(plugin, "leaderboard-line", "rank", rank++, "player", e.name(), "value", board.format(e.value())));
            }
            lore.add(Component.empty());
            lore.add(Text.mini("<yellow>\u25b8 View full ranking"));
            menu.actions.put(slot, () -> detail(p, board));
            menu.inventory.setItem(slot++, item(board.icon, Text.mini("<gold><bold>" + pretty(board.id())), lore));
        }
        button(menu, 22, Gui.back(), () -> main(p));
        show(p, menu);
    }

    private void detail(Player p, Board board) {
        Menu menu = create("leaderboards", 27);
        int slot = 0;
        for (var e : plugin.stats.top(board)) {
            if (slot >= 18) break;
            ItemStack head = item(Material.PLAYER_HEAD, Text.mini((slot == 0 ? "<yellow>" : slot == 1 ? "<white>" : slot == 2 ? "<gold>" : "<gray>") + "#" + (slot + 1) + " <white>" + e.name()),
                    List.of(Text.mini("<green>" + board.format(e.value()))));
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(Bukkit.getOfflinePlayer(e.uuid()));
            head.setItemMeta(meta);
            menu.inventory.setItem(slot++, head);
        }
        button(menu, 22, Gui.back(), () -> boards(p));
        show(p, menu);
    }

    public void reputation(Player p) {
        if (!plugin.enabled("reputation")) return;
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (d == null) return;
        Menu menu = create("reputation", 27);
        int slot = 11;
        for (Board board : Board.values()) {
            if (!board.isReputation()) continue;
            var top = plugin.stats.top(board);
            String rank = "unranked";
            for (int i = 0; i < top.size(); i++) if (top.get(i).name().equals(d.name)) rank = "#" + (i + 1);
            Component name = Text.mini(plugin.cfg("reputation").getString("categories." + board.id() + ".name", board.id()));
            menu.inventory.setItem(slot++, item(board.icon, name, List.of(
                    Component.text("Score: " + board.format(board.value(plugin, d))), Component.text("Rank: " + rank))));
        }
        button(menu, 22, Gui.back(), () -> main(p));
        show(p, menu);
    }

    private void button(Menu menu, int slot, ItemStack icon, Runnable action) {
        menu.inventory.setItem(slot, Gui.hint(icon));
        menu.actions.put(slot, action);
    }

    private static String pretty(String id) {
        String text = id.toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Menu menu)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() != e.getView().getTopInventory()) return;
        Runnable action = menu.actions.get(e.getSlot());
        // opening/closing inventories inside a click event is unsafe
        if (action != null) Bukkit.getScheduler().runTask(plugin, () -> {
            Player p = (Player) e.getWhoClicked();
            if (!p.isOnline()) return;
            Text.sound(plugin, p, "click");
            action.run();
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Menu) e.setCancelled(true);
    }

    public void closeAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu) p.closeInventory();
        }
    }
}
