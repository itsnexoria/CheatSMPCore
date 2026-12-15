package xyz.nexoria.cheatsmp.gui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.NotNull;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;
import java.util.function.Consumer;

/** Shared look and click handling. Pages only display; nothing can be taken out of them. */
public final class Gui implements Listener {
    public static final class Page implements InventoryHolder {
        private final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();
        private Inventory inventory;
        @Override public @NotNull Inventory getInventory() { return inventory; }

        public void set(int slot, ItemStack stack) {
            inventory.setItem(slot, stack);
        }

        public void button(int slot, ItemStack stack, Consumer<ClickType> action) {
            set(slot, stack);
            actions.put(slot, action);
        }
    }

    private final CheatSMPPlugin plugin;

    public Gui(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private static Component line(String mini) {
        return MiniMessage.miniMessage().deserialize(mini).decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    /** Name and tooltip lines are MiniMessage. */
    public static ItemStack icon(Material material, String name, String... lore) {
        return style(new ItemStack(material), name, Arrays.asList(lore));
    }

    public static ItemStack style(ItemStack stack, String name, List<String> lore) {
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(line(name));
        meta.lore(lore.stream().map(l -> line("<gray>" + l)).toList());
        meta.addItemFlags(ItemFlag.values());
        stack.setItemMeta(meta);
        return stack;
    }

    public static Component title(CheatSMPPlugin plugin, String name) {
        return MiniMessage.miniMessage().deserialize(plugin.cfg("menus").getString("title-prefix", "") + "<dark_gray>" + name);
    }

    /** Fills the empty slots in a range with tooltip-free panes. */
    public static void frame(CheatSMPPlugin plugin, Inventory inv, int from, int to) {
        Material material = Material.matchMaterial(plugin.cfg("menus").getString("border", ""));
        if (material == null || !material.isItem() || material.isAir()) return;
        ItemStack pane = new ItemStack(material);
        ItemMeta meta = pane.getItemMeta();
        meta.setHideTooltip(true);
        pane.setItemMeta(meta);
        for (int i = from; i < to && i < inv.getSize(); i++) if (inv.getItem(i) == null) inv.setItem(i, pane);
    }

    public static String bar(long value, long goal) {
        int filled = goal <= 0 ? 20 : (int) Math.max(0, Math.min(20, value * 20 / goal));
        return "<green>" + "|".repeat(filled) + "<dark_gray>" + "|".repeat(20 - filled);
    }

    public Page page(String title, int rows) {
        Page page = new Page();
        page.inventory = Bukkit.createInventory(page, rows * 9, title(plugin, title));
        return page;
    }

    public void show(Player p, Page page) {
        frame(plugin, page.inventory, 0, page.inventory.getSize());
        p.openInventory(page.inventory);
    }

    public void closeAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Page) p.closeInventory();
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Page page)) return;
        e.setCancelled(true);
        var action = e.getClickedInventory() == e.getView().getTopInventory() ? page.actions.get(e.getSlot()) : null;
        ClickType click = e.getClick();
        if (action == null || (!click.isLeftClick() && !click.isRightClick())) return;
        Player p = (Player) e.getWhoClicked();
        // inventories must not be opened or closed inside the click event
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline() || p.getOpenInventory().getTopInventory().getHolder(false) != page) return;
            Text.sound(plugin, p, "click");
            action.accept(click);
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Page) e.setCancelled(true);
    }
}
