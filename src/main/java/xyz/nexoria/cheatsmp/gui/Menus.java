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
        menu.inventory = Bukkit.createInventory(menu, size, Text.mini(plugin.cfg("gui").getString("titles." + title, title)));
        Material filler = Material.matchMaterial(plugin.cfg("gui").getString("filler", ""));
        if (filler != null) {
            ItemStack pane = item(filler, Component.empty(), List.of());
            for (int i = 0; i < size; i++) menu.inventory.setItem(i, pane);
        }
        return menu;
    }

    private static Component plainStyle(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private static ItemStack item(Material material, Component name, List<Component> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(plainStyle(name));
        meta.lore(lore.stream().map(Menus::plainStyle).toList());
        stack.setItemMeta(meta);
        return stack;
    }

    public void main(Player p) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (d == null) return;
        plugin.data.snapshot(p, d);
        Menu menu = create("main", 27);
        Map<String, Runnable> actions = Map.of(
                "profile", () -> p.performCommand("stats"),
                "statistics", () -> p.performCommand("stats"),
                "bounties", () -> bounties(p, 0),
                "leaderboards", () -> boards(p),
                "reputation", () -> reputation(p),
                "help", () -> help(p));
        Map<String, String> modules = Map.of("statistics", "stats", "bounties", "bounties", "leaderboards", "stats", "reputation", "reputation");
        Map<String, Runnable> all = new HashMap<>(actions);
        all.put("events", () -> { p.closeInventory(); plugin.events.status(p); });
        all.forEach((key, action) -> {
            if (!plugin.enabled(modules.getOrDefault(key, "gui"))) return;
            var cfg = plugin.cfg("gui").getConfigurationSection(key.equals("events") ? "events-item" : "items." + key);
            if (cfg == null) return;
            int slot = cfg.getInt("slot");
            Material material = Material.matchMaterial(cfg.getString("material", "STONE"));
            if (material == null || slot < 0 || slot >= 27) return;
            Object[] vars = {"bounty", Board.MONEY.format(plugin.bounties.total(p.getUniqueId())),
                    "kills", d.kills, "deaths", d.deaths, "kdr", Board.KDR.format(d.kdr())};
            ItemStack stack = item(material, Text.mini(cfg.getString("name", key), vars),
                    cfg.getStringList("lore").stream().map(l -> Text.mini(l, vars)).toList());
            if (stack.getItemMeta() instanceof SkullMeta skull) {
                skull.setOwningPlayer(p);
                stack.setItemMeta(skull);
            }
            menu.inventory.setItem(slot, stack);
            menu.actions.put(slot, action);
        });
        p.openInventory(menu.inventory);
    }

    public void bounties(Player p, int page) {
        Menu menu = create("bounties", 54);
        var list = plugin.bounties.sorted();
        for (int i = 0; i < 45 && page * 45 + i < list.size(); i++) {
            var b = list.get(page * 45 + i);
            ItemStack head = item(Material.PLAYER_HEAD, Component.text(b.name), List.of(Component.text("$" + Board.MONEY.format(b.total()))));
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(Bukkit.getOfflinePlayer(b.target));
            head.setItemMeta(meta);
            menu.inventory.setItem(i, head);
        }
        if (page > 0) button(menu, 45, Material.ARROW, "Previous", () -> bounties(p, page - 1));
        button(menu, 49, Material.BARRIER, "Back", () -> main(p));
        if ((page + 1) * 45 < list.size()) button(menu, 53, Material.ARROW, "Next", () -> bounties(p, page + 1));
        p.openInventory(menu.inventory);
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
            menu.actions.put(slot, () -> detail(p, board));
            menu.inventory.setItem(slot++, item(board.icon, Component.text(board.id()), lore));
        }
        button(menu, 22, Material.BARRIER, "Back", () -> main(p));
        p.openInventory(menu.inventory);
    }

    private void detail(Player p, Board board) {
        Menu menu = create("leaderboards", 27);
        int slot = 0;
        for (var e : plugin.stats.top(board)) {
            if (slot >= 18) break;
            ItemStack head = item(Material.PLAYER_HEAD, Component.text("#" + (slot + 1) + " " + e.name()), List.of(Component.text(board.format(e.value()))));
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(Bukkit.getOfflinePlayer(e.uuid()));
            head.setItemMeta(meta);
            menu.inventory.setItem(slot++, head);
        }
        button(menu, 22, Material.BARRIER, "Back", () -> boards(p));
        p.openInventory(menu.inventory);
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
        button(menu, 22, Material.BARRIER, "Back", () -> main(p));
        p.openInventory(menu.inventory);
    }

    private void help(Player p) {
        p.closeInventory();
        plugin.cfg("config").getStringList("rules").forEach(line -> p.sendMessage(Text.mini(line)));
        p.sendMessage(Component.text("/cheatsmp, /events, /pvp on, /stats [player], /bounty, /leaderboard <type>, /top"));
    }

    private void button(Menu menu, int slot, Material material, String name, Runnable action) {
        menu.inventory.setItem(slot, item(material, Component.text(name), List.of()));
        menu.actions.put(slot, action);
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
