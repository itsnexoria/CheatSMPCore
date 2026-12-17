package xyz.nexoria.cheatsmp.gui;

import net.kyori.adventure.text.Component;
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
import org.jetbrains.annotations.NotNull;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.module.OrderModule;

import java.util.*;

/** Browse buy orders with sorting and filters; every action is re-validated by OrderModule. */
public final class OrderMenu implements Listener {
    private enum Sort { PRICE_HIGH, PRICE_LOW, AMOUNT, ITEM }
    private enum Filter { ALL, CAN_FILL, MINE }

    private static final class Menu implements InventoryHolder {
        final List<String> ids = new ArrayList<>();
        Sort sort = Sort.PRICE_HIGH;
        Filter filter = Filter.ALL;
        String search = "";
        int page;
        Inventory inventory;
        @Override public @NotNull Inventory getInventory() { return inventory; }
    }

    private final CheatSMPPlugin plugin;

    public OrderMenu(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void open(Player p, String search) {
        Menu menu = new Menu();
        menu.search = search.toUpperCase(Locale.ROOT);
        menu.inventory = Bukkit.createInventory(menu, 54, Gui.title(plugin, "Buy orders"));
        draw(p, menu);
        p.openInventory(menu.inventory);
    }

    private void draw(Player p, Menu menu) {
        boolean mine = menu.filter == Filter.MINE;
        Comparator<OrderModule.View> order = switch (menu.sort) {
            case PRICE_HIGH -> Comparator.comparingDouble(OrderModule.View::price).reversed();
            case PRICE_LOW -> Comparator.comparingDouble(OrderModule.View::price);
            case AMOUNT -> Comparator.comparingInt(OrderModule.View::remaining).reversed();
            case ITEM -> Comparator.comparing(v -> v.material().name());
        };
        List<OrderModule.View> list = plugin.orders.views().stream()
                .filter(v -> mine ? v.owner().equals(p.getUniqueId()) : v.remaining() > 0)
                .filter(v -> menu.filter != Filter.CAN_FILL || (!v.owner().equals(p.getUniqueId())
                        && p.getInventory().containsAtLeast(new ItemStack(v.material()), 1)))
                .filter(v -> v.material().name().contains(menu.search))
                .sorted(order).toList();
        menu.page = Math.max(0, Math.min(menu.page, (list.size() - 1) / 45));
        menu.inventory.clear();
        menu.ids.clear();
        for (int i = menu.page * 45; i < list.size() && menu.ids.size() < 45; i++) {
            var v = list.get(i);
            List<String> lore = new ArrayList<>(List.of("$" + v.price() + " each", "Wanted: " + v.remaining()));
            if (mine) lore.addAll(List.of("Waiting: " + v.delivered(), "Left-click: claim", "Right-click: cancel"));
            else lore.addAll(List.of("By " + v.ownerName(), "Click: deliver"));
            menu.inventory.setItem(menu.ids.size(), item(v.material(), v.material().name(), lore));
            menu.ids.add(v.id());
        }
        if (menu.page > 0) menu.inventory.setItem(45, Gui.previous());
        menu.inventory.setItem(49, Gui.back());
        menu.inventory.setItem(48, item(Material.HOPPER, "Sort: " + menu.sort, List.of()));
        menu.inventory.setItem(50, item(Material.COMPASS, "Filter: " + menu.filter, List.of("Search: /corder search <item>")));
        if ((menu.page + 1) * 45 < list.size()) menu.inventory.setItem(53, Gui.next());
        Gui.frame(plugin, menu.inventory, 45, 54);
    }

    private static ItemStack item(Material material, String name, List<String> lines) {
        return Gui.icon(material, "<gold>" + name, lines.toArray(String[]::new));
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Menu menu)) return;
        e.setCancelled(true);
        int slot = e.getRawSlot();
        Player p = (Player) e.getWhoClicked();
        if (!plugin.enabled("orders") || slot < 0) return;
        if (slot < menu.ids.size()) {
            String id = menu.ids.get(slot);
            if (menu.filter != Filter.MINE) plugin.orders.fill(p, id);
            else if (e.isRightClick()) plugin.orders.cancel(p, id);
            else if (e.isLeftClick()) plugin.orders.claim(p, id);
        } else if (slot == 49) {
            Bukkit.getScheduler().runTask(plugin, () -> plugin.hub.main(p));
            return;
        } else if (slot == 45 && menu.page > 0) menu.page--;
        else if (slot == 53) menu.page++;
        else if (slot == 48) menu.sort = Sort.values()[(menu.sort.ordinal() + 1) % Sort.values().length];
        else if (slot == 50) menu.filter = Filter.values()[(menu.filter.ordinal() + 1) % Filter.values().length];
        else return;
        // redraw after the database write has had time to land
        draw(p, menu);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.getOpenInventory().getTopInventory().getHolder(false) == menu) draw(p, menu);
        }, 10L);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Menu) e.setCancelled(true);
    }
}
