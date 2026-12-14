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

import java.util.List;

/** /csm config: module toggles on top, common numbers below (left +step, right -step). */
public final class ConfigMenu implements Listener {
    private record Setting(String file, String path, int step) {}
    private static final List<String> MODULES = List.of("combat", "bounties", "stats", "killstreaks", "raids", "reputation", "gui", "protection",
            "zones", "koth", "airdrops", "boss", "discord", "cooldowns", "duels", "gambling", "sinks", "allies", "quests", "achievements",
            "seasons", "limits", "holograms", "assists",
            "shop", "teams", "homes", "tpa", "rtp", "staff", "reports", "scoreboard", "killeffects", "loginstreak", "bloodmoon", "contest",
            "duelkits", "spectate", "indicators", "healthnames", "orders", "dynamicprices", "teamvault", "recruit", "battlepass", "moderation");
    private static final List<Setting> SETTINGS = List.of(
            new Setting("combat", "duration-seconds", 5), new Setting("extras", "combat-log-npc-seconds", 5),
            new Setting("extras", "sinks.bounty-tax-percent", 1), new Setting("extras", "sinks.teleport-fee", 25),
            new Setting("extras", "duels.tax-percent", 1), new Setting("extras", "gambling.tax-percent", 1),
            new Setting("extras", "limits.entities-per-chunk", 10),
            new Setting("protection", "duration-minutes", 5));

    private static final class Holder implements InventoryHolder {
        Inventory inventory;
        @Override public @NotNull Inventory getInventory() { return inventory; }
    }

    private final CheatSMPPlugin plugin;

    public ConfigMenu(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void open(Player p) {
        Holder h = new Holder();
        h.inventory = Bukkit.createInventory(h, 54, Component.text("CheatSMP config"));
        draw(h.inventory);
        p.openInventory(h.inventory);
    }

    private void draw(Inventory inv) {
        for (int i = 0; i < MODULES.size(); i++) {
            boolean on = plugin.enabled(MODULES.get(i));
            inv.setItem(i, item(on ? Material.LIME_DYE : Material.GRAY_DYE, MODULES.get(i), on ? "Enabled" : "Disabled"));
        }
        for (int i = 0; i < SETTINGS.size(); i++) {
            Setting s = SETTINGS.get(i);
            inv.setItem(46 + i, item(Material.COMPARATOR, s.file + ": " + s.path, plugin.cfg(s.file).getInt(s.path) + "  (click +/- " + s.step + ")"));
        }
    }

    private static ItemStack item(Material material, String name, String line) {
        ItemStack stack = new ItemStack(material);
        var meta = stack.getItemMeta();
        meta.displayName(Component.text(name));
        meta.lore(List.of(Component.text(line)));
        stack.setItemMeta(meta);
        return stack;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Holder h)) return;
        e.setCancelled(true);
        Player p = (Player) e.getWhoClicked();
        int slot = e.getRawSlot();
        if (!p.hasPermission("cheatsmp.admin.config") || slot < 0) return;
        if (slot < MODULES.size()) {
            String module = MODULES.get(slot);
            plugin.cfg("modules").set(module, !plugin.enabled(module));
            plugin.saveConfigFile("modules");
            xyz.nexoria.cheatsmp.command.CommandNames.apply(plugin);
            plugin.audit(p.getName() + " set module " + module + " " + plugin.enabled(module));
        } else if (slot >= 46 && slot - 46 < SETTINGS.size()) {
            Setting s = SETTINGS.get(slot - 46);
            int value = Math.max(0, plugin.cfg(s.file).getInt(s.path) + (e.isRightClick() ? -s.step : s.step));
            if (s.path.endsWith("percent")) value = Math.min(100, value);
            plugin.cfg(s.file).set(s.path, value);
            plugin.saveConfigFile(s.file);
            plugin.audit(p.getName() + " set " + s.file + "." + s.path + " " + value);
        } else return;
        draw(h.inventory);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Holder) e.setCancelled(true);
    }
}
