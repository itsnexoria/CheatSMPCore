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
import org.jetbrains.annotations.NotNull;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

/** Click two slots to swap them. Nothing ever moves into the player's inventory. */
public final class KitEditor implements Listener {
    private static final class Editor implements InventoryHolder {
        String kit;
        ItemStack[] base;
        final int[] layout = new int[36]; // inventory slot -> kit slot
        int selected = -1;
        Inventory inventory;
        @Override public @NotNull Inventory getInventory() { return inventory; }
    }

    private final CheatSMPPlugin plugin;

    public KitEditor(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    // hotbar is shown as the bottom row, like a real inventory
    private static int invSlot(int gui) {
        return gui < 27 ? gui + 9 : gui - 27;
    }

    public void open(Player p, String kit) {
        if (!plugin.duelExtras.kits().contains(kit) || plugin.duels.inDuel(p)) { Text.send(plugin, p, "busy"); return; }
        Editor editor = new Editor();
        editor.kit = kit;
        editor.base = plugin.duelExtras.contents(kit);
        System.arraycopy(plugin.duelExtras.layout(p, kit), 0, editor.layout, 0, 36);
        editor.inventory = Bukkit.createInventory(editor, 45, Gui.title(plugin, "Kit: " + kit));
        draw(editor);
        p.openInventory(editor.inventory);
    }

    private void draw(Editor editor) {
        for (int gui = 0; gui < 36; gui++) {
            ItemStack item = editor.base[editor.layout[invSlot(gui)]];
            editor.inventory.setItem(gui, item == null ? null : item.clone());
        }
        editor.inventory.setItem(38, Gui.icon(Material.LIME_DYE, "<green>Save layout", "Click two items to swap them", "Bottom row is your hotbar"));
        editor.inventory.setItem(40, Gui.back());
        editor.inventory.setItem(42, Gui.icon(Material.BARRIER, "<red>Reset", "Back to the default layout"));
        Gui.frame(plugin, editor.inventory, 36, 45);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Editor editor)) return;
        e.setCancelled(true);
        Player p = (Player) e.getWhoClicked();
        int slot = e.getRawSlot();
        if (slot >= 0 && slot < 36) {
            if (editor.selected < 0) {
                editor.selected = slot;
                Text.send(plugin, p, "kit-select");
                return;
            }
            int a = invSlot(editor.selected), b = invSlot(slot), hold = editor.layout[a];
            editor.layout[a] = editor.layout[b];
            editor.layout[b] = hold;
            editor.selected = -1;
        } else if (slot == 38) {
            plugin.duelExtras.saveLayout(p, editor.kit, editor.layout);
            Text.send(plugin, p, "kit-saved", "name", editor.kit);
        } else if (slot == 40) {
            Bukkit.getScheduler().runTask(plugin, () -> plugin.hub.editKit(p));
            return;
        } else if (slot == 42) {
            for (int i = 0; i < 36; i++) editor.layout[i] = i;
            editor.selected = -1;
        } else return;
        draw(editor);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Editor) e.setCancelled(true);
    }
}
