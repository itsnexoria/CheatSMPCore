package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Escrow for wagers. Rows left behind by a restart or crash are refunded on the next start. */
public final class Wallet {
    private record Held(String id, UUID owner, double amount) {}
    private final CheatSMPPlugin plugin;

    public Wallet(CheatSMPPlugin plugin) throws Exception {
        this.plugin = plugin;
        List<Held> stale = plugin.db.call(c -> Database.query(c, "SELECT id, uuid, amount FROM escrow",
                r -> new Held(r.getString(1), UUID.fromString(r.getString(2)), r.getDouble(3)))).get(10, TimeUnit.SECONDS);
        // delayed so the economy plugin has registered
        if (!stale.isEmpty()) Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!plugin.hooks.hasEconomy()) return;
            stale.forEach(h -> pay(List.of(h.id), h.owner, h.amount));
        }, 100L);
    }

    /** Withdraws into escrow; failed runs if nothing was taken. */
    public void hold(Player p, double amount, Consumer<String> held, Runnable failed) {
        if (!plugin.hooks.hasEconomy() || !plugin.hooks.withdraw(p, amount)) {
            Text.send(plugin, p, "too-poor");
            failed.run();
            return;
        }
        String id = UUID.randomUUID().toString();
        plugin.db.then(plugin.db.update("INSERT INTO escrow (id,uuid,amount) VALUES (?,?,?)", id, p.getUniqueId().toString(), amount),
                rows -> held.accept(id), () -> {
                    plugin.hooks.deposit(p, amount);
                    Text.send(plugin, p, "db-error");
                    failed.run();
                });
    }

    /** Deletes the escrow rows in one transaction, then pays. */
    public void pay(List<String> ids, UUID payee, double amount) {
        List<String> copy = List.copyOf(ids);
        plugin.db.then(plugin.db.call(c -> {
            c.setAutoCommit(false);
            try {
                for (String id : copy) Database.exec(c, "DELETE FROM escrow WHERE id = ?", id);
                c.commit();
            } catch (java.sql.SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
            return true;
        }), ok -> {
            if (amount > 0) plugin.hooks.deposit(Bukkit.getOfflinePlayer(payee), amount);
        }, () -> plugin.getLogger().severe("Escrow payout delayed until restart for " + payee));
    }
}
