package xyz.nexoria.cheatsmp.module;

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
import xyz.nexoria.cheatsmp.gui.Gui;
import xyz.nexoria.cheatsmp.util.Text;

import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;
import java.io.IOException;
import java.util.*;

/** Server shop. Only plain items can be sold, so named or enchanted gear is never taken. */
public final class ShopModule implements Listener {
    private static final class Shop implements InventoryHolder {
        final List<Material> items = new ArrayList<>();
        Inventory inventory;
        @Override public @NotNull Inventory getInventory() { return inventory; }
    }

    private final CheatSMPPlugin plugin;

    private final File file;
    private final YamlConfiguration market;

    public ShopModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "market.yml");
        this.market = YamlConfiguration.loadConfiguration(file);
    }

    private double multiplier(Material m) {
        return plugin.enabled("dynamicprices") ? market.getDouble(m.name(), 1) : 1;
    }

    private void trade(Material m, int items) {
        var c = plugin.cfg("social");
        double next = multiplier(m) + items * c.getDouble("market.step-per-item");
        market.set(m.name(), Math.max(c.getDouble("market.min-multiplier"), Math.min(c.getDouble("market.max-multiplier"), next)));
    }

    private double buyPrice(Material m) {
        return Math.round(price(m, "buy") * multiplier(m) * 100) / 100.0;
    }

    /** Called every minute: prices drift back to normal. */
    public void recover() {
        double step = plugin.cfg("social").getDouble("market.recovery-per-minute");
        for (String name : market.getKeys(false)) {
            double now = market.getDouble(name);
            market.set(name, Math.abs(now - 1) <= step ? null : now - Math.signum(now - 1) * step);
        }
    }

    public void save() {
        try {
            market.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save market.yml: " + e.getMessage());
        }
    }

    private double price(Material m, String side) {
        return Math.max(0, plugin.cfg("shop").getDouble("items." + m.name() + "." + side));
    }

    /** A sell price that isn't below the buy price would print money, so it is ignored. */
    private double sellPrice(Material m) {
        double buy = price(m, "buy"), sell = price(m, "sell");
        if (buy > 0 && sell >= buy) return 0;
        if (!plugin.enabled("dynamicprices") || buy <= 0) return sell;
        // never above the cheapest possible buy price, so buying low and selling high can't print money
        double ceiling = buy * plugin.cfg("social").getDouble("market.min-multiplier") * 0.9;
        return Math.floor(Math.min(sell * multiplier(m), ceiling) * 100) / 100;
    }

    public void open(Player p) {
        Shop shop = new Shop();
        shop.inventory = Bukkit.createInventory(shop, 54, Gui.title(plugin, "Shop"));
        var section = plugin.cfg("shop").getConfigurationSection("items");
        if (section != null) for (String name : section.getKeys(false)) {
            Material m = Material.matchMaterial(name);
            if (m == null || !m.isItem() || shop.items.size() >= 54) continue;
            ItemStack stack = Gui.style(new ItemStack(m), "<gold>" + pretty(m), List.of(
                    "Buy <green>$" + buyPrice(m), "Sell <yellow>$" + sellPrice(m), "",
                    "<green>Left<gray>: buy 1  <green>Shift<gray>: stack", "<yellow>Right<gray>: sell 1  <yellow>Shift<gray>: all"));
            shop.inventory.setItem(shop.items.size(), stack);
            shop.items.add(m);
        }
        Gui.frame(plugin, shop.inventory, 0, 54);
        p.openInventory(shop.inventory);
    }

    private static String pretty(Material m) {
        String name = m.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private void buy(Player p, Material m, int amount) {
        double cost = buyPrice(m) * amount;
        if (cost <= 0) return;
        if (!plugin.hooks.hasEconomy() || !plugin.hooks.withdraw(p, cost)) { Text.send(plugin, p, "too-poor"); return; }
        p.getInventory().addItem(new ItemStack(m, amount)).values().forEach(left -> p.getWorld().dropItem(p.getLocation(), left));
        trade(m, amount);
        Text.send(plugin, p, "shop-bought", "amount", amount, "item", m.name().toLowerCase(Locale.ROOT), "price", cost);
    }

    public void sell(Player p, Material m, int limit) {
        double each = sellPrice(m);
        if (each <= 0 || !plugin.hooks.hasEconomy()) { Text.send(plugin, p, "shop-nothing"); return; }
        ItemStack plain = new ItemStack(m);
        ItemStack[] contents = p.getInventory().getStorageContents();
        int sold = 0;
        for (int i = 0; i < contents.length && sold < limit; i++) {
            ItemStack item = contents[i];
            if (item == null || !item.isSimilar(plain)) continue;
            int take = Math.min(item.getAmount(), limit - sold);
            sold += take;
            item.setAmount(item.getAmount() - take);
        }
        if (sold == 0) { Text.send(plugin, p, "shop-nothing"); return; }
        p.getInventory().setStorageContents(contents);
        plugin.hooks.deposit(p, sold * each);
        trade(m, -sold);
        Text.send(plugin, p, "shop-sold", "amount", sold, "item", m.name().toLowerCase(Locale.ROOT), "price", sold * each);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Shop shop)) return;
        e.setCancelled(true);
        int slot = e.getRawSlot();
        if (slot < 0 || slot >= shop.items.size() || !plugin.enabled("shop")) return;
        Player p = (Player) e.getWhoClicked();
        Material m = shop.items.get(slot);
        if (e.isRightClick()) sell(p, m, e.isShiftClick() ? Integer.MAX_VALUE : 1);
        else if (e.isLeftClick()) buy(p, m, e.isShiftClick() ? m.getMaxStackSize() : 1);
        else return;
        Bukkit.getScheduler().runTask(plugin, () -> { if (p.getOpenInventory().getTopInventory().getHolder(false) == shop) open(p); });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Shop) e.setCancelled(true);
    }
}
