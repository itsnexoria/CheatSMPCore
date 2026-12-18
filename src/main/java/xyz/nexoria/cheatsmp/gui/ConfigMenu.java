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
            "duelkits", "spectate", "indicators", "healthnames", "orders", "dynamicprices", "teamvault", "recruit", "battlepass", "moderation",
            "ledger", "playtimerewards", "guide", "announcements", "objectives", "contracts", "challenges", "tournaments", "recap", "appeals", "alts", "teambank", "placeholders", "rewards");
    private static final List<Setting> SETTINGS = List.of(
            new Setting("combat", "duration-seconds", 5), new Setting("extras", "combat-log-npc-seconds", 5),
            new Setting("extras", "sinks.bounty-tax-percent", 1), new Setting("extras", "sinks.teleport-fee", 25),
            new Setting("extras", "duels.tax-percent", 1), new Setting("extras", "gambling.tax-percent", 1),
            new Setting("extras", "limits.entities-per-chunk", 10),
            new Setting("protection", "duration-minutes", 5));

    private static final int PER_PAGE = 45;

    private static final class Holder implements InventoryHolder {
        int page;
        boolean settings;
        Inventory inventory;
        @Override public @NotNull Inventory getInventory() { return inventory; }
    }

    private final CheatSMPPlugin plugin;

    public ConfigMenu(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void open(Player p) {
        Holder h = new Holder();
        h.inventory = Bukkit.createInventory(h, 54, Gui.title(plugin, "Config"));
        draw(h);
        p.openInventory(h.inventory);
    }

    private static int settingSlot(int index) {
        return 10 + index + (index / 7) * 2;
    }

    private void draw(Holder h) {
        Inventory inv = h.inventory;
        inv.clear();
        if (h.settings) {
            for (int i = 0; i < SETTINGS.size(); i++) {
                Setting s = SETTINGS.get(i);
                inv.setItem(settingSlot(i), Gui.icon(Material.COMPARATOR, "<gold>" + s.path, "File: " + s.file + ".yml", "Value: <white>" + plugin.cfg(s.file).getInt(s.path),
                        "<green>Left<gray>: +" + s.step, "<red>Right<gray>: -" + s.step));
            }
        } else {
            h.page = Math.max(0, Math.min(h.page, (MODULES.size() - 1) / PER_PAGE));
            for (int i = 0; i < PER_PAGE && h.page * PER_PAGE + i < MODULES.size(); i++) {
                String module = MODULES.get(h.page * PER_PAGE + i);
                boolean on = plugin.enabled(module);
                inv.setItem(i, Gui.icon(on ? Material.LIME_DYE : Material.GRAY_DYE, (on ? "<green>" : "<red>") + module,
                        on ? "Enabled" : "Disabled", "<yellow>▸ Click to toggle"));
            }
            if (h.page > 0) inv.setItem(45, Gui.previous());
            if ((h.page + 1) * PER_PAGE < MODULES.size()) inv.setItem(53, Gui.next());
        }
        inv.setItem(47, h.settings ? Gui.icon(Material.LIME_DYE, "<yellow>Modules", "<yellow>▸ Click to switch")
                : Gui.icon(Material.COMPARATOR, "<yellow>Settings", "<yellow>▸ Click to switch"));
        inv.setItem(49, Gui.back());
        Gui.frame(plugin, inv, 0, inv.getSize());
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Holder h)) return;
        e.setCancelled(true);
        Player p = (Player) e.getWhoClicked();
        int slot = e.getRawSlot();
        if (slot < 0 || slot >= 54) return;
        if (slot == 49) {
            Bukkit.getScheduler().runTask(plugin, () -> plugin.hub.main(p));
            return;
        }
        if (!p.hasPermission("cheatsmp.admin.config")) return;
        if (slot == 47) {
            h.settings = !h.settings;
            h.page = 0;
        } else if (!h.settings && slot == 45 && h.page > 0) {
            h.page--;
        } else if (!h.settings && slot == 53 && (h.page + 1) * PER_PAGE < MODULES.size()) {
            h.page++;
        } else if (!h.settings && slot < PER_PAGE && h.page * PER_PAGE + slot < MODULES.size()) {
            String module = MODULES.get(h.page * PER_PAGE + slot);
            plugin.cfg("modules").set(module, !plugin.enabled(module));
            plugin.saveConfigFile("modules");
            xyz.nexoria.cheatsmp.command.CommandNames.apply(plugin);
            plugin.audit(p.getName() + " set module " + module + " " + plugin.enabled(module));
        } else if (h.settings) {
            int index = -1;
            for (int i = 0; i < SETTINGS.size(); i++) if (settingSlot(i) == slot) index = i;
            if (index < 0) return;
            Setting s = SETTINGS.get(index);
            int value = Math.max(0, plugin.cfg(s.file).getInt(s.path) + (e.isRightClick() ? -s.step : s.step));
            if (s.path.endsWith("percent")) value = Math.min(100, value);
            plugin.cfg(s.file).set(s.path, value);
            plugin.saveConfigFile(s.file);
            plugin.audit(p.getName() + " set " + s.file + "." + s.path + " " + value);
        } else return;
        draw(h);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Holder) e.setCancelled(true);
    }
}
