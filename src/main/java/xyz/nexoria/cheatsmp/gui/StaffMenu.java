package xyz.nexoria.cheatsmp.gui;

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
import org.bukkit.inventory.meta.SkullMeta;
import org.jetbrains.annotations.NotNull;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.command.CommandNames;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Buttons run the normal commands, so every permission check still applies. */
public final class StaffMenu implements Listener {
    private static final class Menu implements InventoryHolder {
        final Map<Integer, Runnable> actions = new HashMap<>();
        Inventory inventory;
        @Override public @NotNull Inventory getInventory() { return inventory; }
    }

    private final CheatSMPPlugin plugin;

    public StaffMenu(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private Menu create(String title, int size) {
        Menu menu = new Menu();
        menu.inventory = Bukkit.createInventory(menu, size, Gui.title(plugin, title));
        return menu;
    }

    private void button(Menu menu, int slot, ItemStack stack, String name, Runnable action) {
        Gui.style(stack, "<gold>" + name, List.of("<yellow>▸ Click"));
        menu.inventory.setItem(slot, stack);
        menu.actions.put(slot, action);
    }

    private void nav(Menu menu, int slot, ItemStack icon, Runnable action) {
        menu.inventory.setItem(slot, Gui.hint(icon));
        menu.actions.put(slot, action);
    }

    public void open(Player staff, int page) {
        Menu menu = create("Staff: players", 54);
        List<? extends Player> online = Bukkit.getOnlinePlayers().stream().toList();
        for (int i = 0; i < 45 && page * 45 + i < online.size(); i++) {
            Player target = online.get(page * 45 + i);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            if (head.getItemMeta() instanceof SkullMeta skull) {
                skull.setOwningPlayer(target);
                head.setItemMeta(skull);
            }
            button(menu, i, head, target.getName(), () -> player(staff, target.getName()));
        }
        if (page > 0) nav(menu, 45, Gui.previous(), () -> open(staff, page - 1));
        if ((page + 1) * 45 < online.size()) nav(menu, 53, Gui.next(), () -> open(staff, page + 1));
        button(menu, 47, new ItemStack(Material.BOOK), "Reports", () -> plugin.staffTools.reports(staff, 0));
        nav(menu, 48, Gui.icon(Material.BELL, "<yellow>Appeals", "Players asking for a second look"), () -> plugin.staffTools.appeals(staff, 0));
        nav(menu, 49, Gui.back(), () -> plugin.hub.main(staff));
        nav(menu, 50, Gui.icon(Material.WRITABLE_BOOK, "<yellow>Audit log", "Recent staff and system actions"), () -> plugin.staffTools.audit(staff, null, 0));
        Gui.frame(plugin, menu.inventory, 0, menu.inventory.getSize());
        staff.openInventory(menu.inventory);
    }

    public void player(Player staff, String name) {
        Menu menu = create("Staff: " + name, 27);
        String[][] actions = {
                {"PAPER", "Warn", "warn %s Staff warning"}, {"STRING", "Mute 1 hour", "mute %s 1h Muted by staff"},
                {"COBWEB", "Mute 1 day", "mute %s 1d Muted by staff"}, {"IRON_BARS", "Ban 1 day", "ban %s 1d Banned by staff"},
                {"BEDROCK", "Ban permanently", "ban %s perm Banned by staff"}, {"BOOK", "History", "history %s"},
                {"PACKED_ICE", "Freeze / unfreeze", "freeze %s"}, {"CHEST", "Saved deaths", "csm rollback %s"},
                {"MILK_BUCKET", "Unmute", "unmute %s"}};
        int slot = 9;
        for (String[] a : actions) {
            String command = "cheatsmpcore:" + a[2].formatted(name);
            // a permanent ban needs a second click on a confirm button
            Runnable action = a[1].equals("Ban permanently") ? () -> confirm(staff, command) : () -> run(staff, command);
            button(menu, slot++, new ItemStack(Material.valueOf(a[0])), a[1], action);
        }
        nav(menu, 22, Gui.back(), () -> open(staff, 0));
        nav(menu, 5, Gui.icon(Material.IRON_AXE, "<red>Punish", "One-click templates"), () -> plugin.staffTools.templates(staff, name));
        nav(menu, 4, Gui.icon(Material.WRITABLE_BOOK, "<gold>Notes", "Private staff notes"), () -> plugin.data.find(name, d -> {
            if (d != null) plugin.staffTools.notes(staff, d.uuid, d.name, 0);
        }));
        Gui.frame(plugin, menu.inventory, 0, menu.inventory.getSize());
        staff.openInventory(menu.inventory);
    }

    private void confirm(Player staff, String command) {
        Menu menu = create("Confirm permanent ban", 9);
        button(menu, 2, new ItemStack(Material.RED_WOOL), "Confirm", () -> run(staff, command));
        button(menu, 6, new ItemStack(Material.LIME_WOOL), "Cancel", staff::closeInventory);
        Gui.frame(plugin, menu.inventory, 0, menu.inventory.getSize());
        staff.openInventory(menu.inventory);
    }

    private void run(Player staff, String command) {
        staff.closeInventory();
        staff.performCommand(CommandNames.resolve(command));
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Menu menu)) return;
        e.setCancelled(true);
        Player p = (Player) e.getWhoClicked();
        Runnable action = e.getClickedInventory() == e.getView().getTopInventory() ? menu.actions.get(e.getSlot()) : null;
        if (action != null && p.hasPermission("cheatsmp.admin.staffgui")) Bukkit.getScheduler().runTask(plugin, action);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Menu) e.setCancelled(true);
    }
}
