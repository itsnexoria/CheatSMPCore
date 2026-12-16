package xyz.nexoria.cheatsmp.module;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.NotNull;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.gui.Gui;
import xyz.nexoria.cheatsmp.module.event.Rewards;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.ArrayList;
import java.util.List;

/** Stored on the player as "season:xp:claimedTier", so an old season reads as empty. */
public final class BattlePass implements Listener {
    private static final class Menu implements InventoryHolder {
        Inventory inventory;
        @Override public @NotNull Inventory getInventory() { return inventory; }
    }

    private final CheatSMPPlugin plugin;

    public BattlePass(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private NamespacedKey key() {
        return new NamespacedKey(plugin, "pass");
    }

    /** {xp, claimed tier} for the running season. */
    private long[] read(Player p) {
        String[] s = p.getPersistentDataContainer().getOrDefault(key(), PersistentDataType.STRING, "0:0:0").split(":");
        if (Integer.parseInt(s[0]) != plugin.seasons.current()) return new long[]{0, 0};
        return new long[]{Long.parseLong(s[1]), Long.parseLong(s[2])};
    }

    private void write(Player p, long xp, long claimed) {
        p.getPersistentDataContainer().set(key(), PersistentDataType.STRING, plugin.seasons.current() + ":" + xp + ":" + claimed);
    }

    public void add(Player p, long xp) {
        if (!plugin.enabled("battlepass") || xp <= 0) return;
        long[] data = read(p);
        write(p, data[0] + xp, data[1]);
        Text.send(plugin, p, "pass-xp", "xp", xp);
    }

    private int tiers() {
        var s = plugin.cfg("pass").getConfigurationSection("tiers");
        int count = 0;
        while (s != null && s.contains(String.valueOf(count + 1))) count++;
        return Math.min(45, count);
    }

    private long perTier() {
        return Math.max(1, plugin.cfg("pass").getLong("xp-per-tier"));
    }

    public void open(Player p) {
        Menu menu = new Menu();
        menu.inventory = Bukkit.createInventory(menu, 54, Gui.title(plugin, "Battle pass"));
        draw(p, menu.inventory);
        p.openInventory(menu.inventory);
    }

    private void draw(Player p, Inventory inv) {
        long[] data = read(p);
        long reached = data[0] / perTier();
        for (int tier = 1; tier <= tiers(); tier++) {
            Material icon = tier <= data[1] ? Material.LIME_DYE : tier <= reached ? Material.CHEST : Material.GRAY_DYE;
            List<Component> lore = new ArrayList<>();
            double money = plugin.cfg("pass").getDouble("tiers." + tier + ".money");
            if (money > 0) lore.add(Component.text("$" + money));
            plugin.cfg("pass").getStringList("tiers." + tier + ".commands").forEach(c -> lore.add(Component.text(c.replace("give {player} ", ""))));
            lore.add(Component.text(tier <= data[1] ? "Claimed" : tier <= reached ? "Ready" : "Locked"));
            inv.setItem(tier - 1, item(icon, "Tier " + tier, lore));
        }
        inv.setItem(47, item(Material.EMERALD, "Claim all", List.of(Component.text("XP " + data[0] + " / " + (reached + 1) * perTier()))));
        inv.setItem(49, Gui.back());
        Gui.frame(plugin, inv, 0, inv.getSize());
    }

    private static ItemStack item(Material material, String name, List<Component> lore) {
        var plain = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText();
        String colour = material == Material.LIME_DYE ? "<green>" : material == Material.CHEST ? "<gold>" : material == Material.EMERALD ? "<yellow>" : "<gray>";
        return Gui.icon(material, colour + name, lore.stream().map(plain::serialize).toArray(String[]::new));
    }

    private void claim(Player p) {
        long[] data = read(p);
        long upTo = Math.min(tiers(), data[0] / perTier());
        if (upTo <= data[1]) { Text.send(plugin, p, "pass-nothing"); return; }
        write(p, data[0], upTo); // marked before paying
        for (long tier = data[1] + 1; tier <= upTo; tier++) {
            Rewards.give(plugin, p, plugin.cfg("pass").getConfigurationSection("tiers." + tier));
        }
        p.saveData();
        Text.send(plugin, p, "pass-claimed", "count", upTo - data[1]);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Menu menu)) return;
        e.setCancelled(true);
        Player p = (Player) e.getWhoClicked();
        if (e.getRawSlot() == 49) { Bukkit.getScheduler().runTask(plugin, () -> plugin.hub.main(p)); return; }
        if (e.getRawSlot() != 47 || !plugin.enabled("battlepass")) return;
        claim(p);
        draw(p, menu.inventory);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Menu) e.setCancelled(true);
    }
}
