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
        int page, total;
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

    private final Map<UUID, Integer> pages = new HashMap<>();

    public void open(Player p) {
        open(p, 0);
    }

    /** Redraws the page the player was last on. */
    private void reopen(Player p) {
        open(p, pages.getOrDefault(p.getUniqueId(), 0));
    }

    private void open(Player p, int page) {
        List<Material> all = new ArrayList<>();
        var section = plugin.cfg("shop").getConfigurationSection("items");
        if (section != null) for (String name : section.getKeys(false)) {
            Material m = Material.matchMaterial(name);
            if (m != null && m.isItem()) all.add(m);
        }
        Shop shop = new Shop();
        shop.total = all.size();
        shop.page = Math.max(0, Math.min(page, Math.max(0, (all.size() - 1) / 45)));
        pages.put(p.getUniqueId(), shop.page);
        shop.inventory = Bukkit.createInventory(shop, 54, Gui.title(plugin, "Shop"));
        for (int i = shop.page * 45; i < all.size() && shop.items.size() < 45; i++) {
            Material m = all.get(i);
            ItemStack stack = Gui.style(new ItemStack(m), "<gold>" + pretty(m), List.of(
                    "Buy <green>$" + buyPrice(m), "Sell <yellow>$" + sellPrice(m), "",
                    "<green>Left<gray>: buy 1  <green>Shift<gray>: stack", "<yellow>Right<gray>: sell 1  <yellow>Shift<gray>: all"));
            shop.inventory.setItem(shop.items.size(), stack);
            shop.items.add(m);
        }
        if (shop.page > 0) shop.inventory.setItem(45, Gui.previous());
        shop.inventory.setItem(49, Gui.back());
        if ((shop.page + 1) * 45 < all.size()) shop.inventory.setItem(53, Gui.next());
        Gui.frame(plugin, shop.inventory, 0, 54);
        p.openInventory(shop.inventory);
    }

    private static String pretty(Material m) {
        String name = m.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    private void buy(Player p, Material m, int amount) {
        buy(p, m, amount, false);
    }

    private void buy(Player p, Material m, int amount, boolean confirmed) {
        double cost = buyPrice(m) * amount;
        if (cost <= 0) return;
        double above = plugin.cfg("features").getDouble("confirm.shop-above", 0);
        if (!confirmed && above > 0 && cost >= above) {
            // opened a tick later: inventories cannot change inside the click event
            Bukkit.getScheduler().runTask(plugin, () -> plugin.hub.confirm(p, "Buy " + amount + "x " + pretty(m) + " for $" + String.format(Locale.US, "%,.2f", cost),
                    () -> { buy(p, m, amount, true); reopen(p); }, () -> reopen(p)));
            return;
        }
        plugin.ledger.note(m.name(), amount);
        if (!plugin.hooks.hasEconomy() || !plugin.hooks.withdraw(p, cost)) { Text.send(plugin, p, "too-poor"); return; }
        p.getInventory().addItem(new ItemStack(m, amount)).values().forEach(left -> p.getWorld().dropItem(p.getLocation(), left));
        trade(m, amount);
        if (plugin.enabled("objectives")) plugin.quests.progress(p, "TRADE", amount);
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
        plugin.ledger.note(m.name(), sold);
        plugin.hooks.deposit(p, sold * each);
        trade(m, -sold);
        if (plugin.enabled("objectives")) plugin.quests.progress(p, "TRADE", sold);
        Text.send(plugin, p, "shop-sold", "amount", sold, "item", m.name().toLowerCase(Locale.ROOT), "price", sold * each);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Shop shop)) return;
        e.setCancelled(true);
        int slot = e.getRawSlot();
        if (slot < 0) return;
        Player p = (Player) e.getWhoClicked();
        if (slot == 49) { Bukkit.getScheduler().runTask(plugin, () -> plugin.hub.main(p)); return; }
        if (slot == 45 && shop.page > 0) { Bukkit.getScheduler().runTask(plugin, () -> open(p, shop.page - 1)); return; }
        if (slot == 53 && (shop.page + 1) * 45 < shop.total) { Bukkit.getScheduler().runTask(plugin, () -> open(p, shop.page + 1)); return; }
        if (slot >= shop.items.size() || !plugin.enabled("shop")) return;
        Material m = shop.items.get(slot);
        if (e.isRightClick()) sell(p, m, e.isShiftClick() ? Integer.MAX_VALUE : 1);
        else if (e.isLeftClick()) buy(p, m, e.isShiftClick() ? m.getMaxStackSize() : 1);
        else return;
        Bukkit.getScheduler().runTask(plugin, () -> { if (p.getOpenInventory().getTopInventory().getHolder(false) == shop) reopen(p); });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Shop) e.setCancelled(true);
    }
}
