package xyz.nexoria.cheatsmp.module;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * Buy orders. The unfilled part of an order holds its money; delivered items wait for the owner.
 * The cache is changed first (main thread), and nothing is handed out until the database agrees.
 */
public final class OrderModule {
    private static final class Order {
        String id, ownerName;
        UUID owner;
        Material material;
        int remaining, delivered;
        double price;
    }

    public record View(String id, UUID owner, String ownerName, Material material, int remaining, int delivered, double price) {}

    private final CheatSMPPlugin plugin;
    private final Map<String, Order> orders = new LinkedHashMap<>();
    private final Set<UUID> creating = new HashSet<>();

    public OrderModule(CheatSMPPlugin plugin) throws Exception {
        this.plugin = plugin;
        plugin.db.call(c -> Database.query(c, "SELECT id, owner, owner_name, material, remaining, price, delivered FROM orders", r -> {
            Order o = new Order();
            o.id = r.getString(1);
            o.owner = UUID.fromString(r.getString(2));
            o.ownerName = r.getString(3);
            o.material = Material.matchMaterial(r.getString(4));
            o.remaining = r.getInt(5);
            o.price = r.getDouble(6);
            o.delivered = r.getInt(7);
            return o;
        })).get(10, TimeUnit.SECONDS).forEach(o -> { if (o.material != null) orders.put(o.id, o); });
    }

    public List<View> views() {
        return orders.values().stream().map(o -> new View(o.id, o.owner, o.ownerName, o.material, o.remaining, o.delivered, o.price)).toList();
    }

    private final Map<UUID, String> awaiting = new HashMap<>();
    private final Map<UUID, Long> awaitingUntil = new HashMap<>();

    /** A large order is only placed when the same command is repeated shortly after. */
    private boolean confirmed(Player p, String signature) {
        long now = System.currentTimeMillis();
        awaitingUntil.entrySet().removeIf(entry -> {
            if (entry.getValue() >= now) return false;
            awaiting.remove(entry.getKey());
            return true;
        });
        if (signature.equals(awaiting.get(p.getUniqueId())) && now < awaitingUntil.getOrDefault(p.getUniqueId(), 0L)) {
            awaiting.remove(p.getUniqueId());
            return true;
        }
        awaiting.put(p.getUniqueId(), signature);
        awaitingUntil.put(p.getUniqueId(), now + plugin.cfg("features").getLong("confirm.order-seconds", 30) * 1000);
        return false;
    }

    public void create(Player p, String materialName, int amount, double price) {
        var c = plugin.cfg("social");
        Material m = Material.matchMaterial(materialName);
        if (m == null || !m.isItem() || m.isAir() || amount < 1 || amount > c.getInt("orders.max-amount") || !(price >= 0.1 && price <= 1_000_000)
                || creating.contains(p.getUniqueId())
                || orders.values().stream().filter(o -> o.owner.equals(p.getUniqueId())).count() >= c.getInt("orders.max-per-player")) {
            Text.send(plugin, p, "busy");
            return;
        }
        double each = Math.floor(price * 100) / 100, cost = each * amount;
        double above = plugin.cfg("features").getDouble("confirm.order-above", 0);
        if (above > 0 && cost >= above && !confirmed(p, m.name() + ":" + amount + ":" + each)) {
            Text.send(plugin, p, "confirm-again", "price", String.format(java.util.Locale.US, "%,.2f", cost),
                    "seconds", plugin.cfg("features").getLong("confirm.order-seconds", 30));
            return;
        }
        plugin.ledger.note(m.name(), amount);
        if (!plugin.hooks.hasEconomy() || !plugin.hooks.withdraw(p, cost)) { Text.send(plugin, p, "too-poor"); return; }
        creating.add(p.getUniqueId());
        Order o = new Order();
        o.id = UUID.randomUUID().toString().substring(0, 8);
        o.owner = p.getUniqueId();
        o.ownerName = p.getName();
        o.material = m;
        o.remaining = amount;
        o.price = each;
        plugin.db.then(plugin.db.update("INSERT INTO orders (id,owner,owner_name,material,remaining,price,delivered) VALUES (?,?,?,?,?,?,0)",
                o.id, o.owner.toString(), o.ownerName, m.name(), amount, each), rows -> {
            creating.remove(o.owner);
            orders.put(o.id, o);
            Text.send(plugin, p, "order-created", "id", o.id);
        }, () -> {
            creating.remove(o.owner);
            plugin.hooks.deposit(p, cost);
            Text.send(plugin, p, "db-error");
        });
    }

    public void fill(Player p, String id) {
        Order o = orders.get(id);
        if (o == null || o.remaining <= 0 || o.owner.equals(p.getUniqueId()) || !plugin.hooks.hasEconomy()) { Text.send(plugin, p, "busy"); return; }
        ItemStack plain = new ItemStack(o.material);
        ItemStack[] contents = p.getInventory().getStorageContents();
        int taken = 0;
        for (ItemStack item : contents) {
            if (item == null || !item.isSimilar(plain) || taken >= o.remaining) continue;
            int n = Math.min(item.getAmount(), o.remaining - taken);
            taken += n;
            item.setAmount(item.getAmount() - n);
        }
        if (taken == 0) { Text.send(plugin, p, "shop-nothing"); return; }
        p.getInventory().setStorageContents(contents);
        int amount = taken;
        o.remaining -= amount;
        double pay = amount * o.price * (1 - plugin.cfg("social").getDouble("orders.tax-percent") / 100);
        plugin.db.then(plugin.db.update("UPDATE orders SET remaining = remaining - ?, delivered = delivered + ? WHERE id = ?", amount, amount, id), rows -> {
            o.delivered += amount;
            plugin.ledger.note(o.material.name(), amount);
            plugin.hooks.deposit(p, pay);
            if (plugin.enabled("objectives")) plugin.quests.progress(p, "TRADE", amount);
            Text.send(plugin, p, "order-filled", "amount", amount, "item", o.material.name(), "price", pay);
            Player owner = Bukkit.getPlayer(o.owner);
            if (owner != null) Text.send(plugin, owner, "order-delivery", "amount", amount, "item", o.material.name(), "id", id);
        }, () -> {
            o.remaining += amount;
            Player seller = Bukkit.getPlayer(p.getUniqueId());
            if (seller != null) give(seller, o.material, amount);
            else plugin.getLogger().severe("Return " + amount + " " + o.material + " to " + p.getName() + " (database error)");
        });
    }

    private static void give(Player p, Material m, int amount) {
        for (int left = amount; left > 0; left -= m.getMaxStackSize()) {
            p.getInventory().addItem(new ItemStack(m, Math.min(left, m.getMaxStackSize()))).values()
                    .forEach(rest -> p.getWorld().dropItem(p.getLocation(), rest));
        }
    }

    public void claim(Player p, String id) {
        Order o = orders.get(id);
        if (o == null || !o.owner.equals(p.getUniqueId()) || o.delivered <= 0) { Text.send(plugin, p, "busy"); return; }
        int amount = o.delivered;
        o.delivered = 0;
        plugin.db.then(plugin.db.update("UPDATE orders SET delivered = delivered - ? WHERE id = ?", amount, id), rows -> {
            if (Bukkit.getPlayer(p.getUniqueId()) == p && !p.isDead()) {
                give(p, o.material, amount);
                Text.send(plugin, p, "order-claimed", "amount", amount);
                prune(o);
            } else {
                o.delivered += amount;
                plugin.db.update("UPDATE orders SET delivered = delivered + ? WHERE id = ?", amount, id);
            }
        }, () -> o.delivered += amount);
    }

    public void cancel(Player p, String id) {
        Order o = orders.get(id);
        if (o == null || !o.owner.equals(p.getUniqueId()) || o.remaining <= 0) { Text.send(plugin, p, "busy"); return; }
        int amount = o.remaining;
        o.remaining = 0;
        plugin.db.then(plugin.db.update("UPDATE orders SET remaining = remaining - ? WHERE id = ?", amount, id), rows -> {
            plugin.hooks.deposit(p, amount * o.price);
            Text.send(plugin, p, "order-cancelled", "amount", amount * o.price);
            prune(o);
        }, () -> o.remaining += amount);
    }

    private void prune(Order o) {
        if (o.remaining > 0 || o.delivered > 0) return;
        orders.remove(o.id);
        plugin.db.update("DELETE FROM orders WHERE id = ? AND remaining <= 0 AND delivered <= 0", o.id);
    }

    public void list(Player p, boolean own) {
        var shown = orders.values().stream().filter(o -> own ? o.owner.equals(p.getUniqueId()) : o.remaining > 0).limit(20).toList();
        if (shown.isEmpty()) p.sendMessage(Component.text("No orders. /corder create <item> <amount> <price each>"));
        for (Order o : shown) {
            var line = Text.msg(plugin, "order-line", "id", o.id, "amount", own ? o.remaining + " open, " + o.delivered + " waiting" : o.remaining,
                    "item", o.material.name(), "price", o.price, "player", o.ownerName);
            String command = "/cheatsmpcore:order " + (own ? (o.delivered > 0 ? "claim " : "cancel ") : "fill ") + o.id;
            p.sendMessage(line.clickEvent(net.kyori.adventure.text.event.ClickEvent.suggestCommand(command)));
        }
    }
}
