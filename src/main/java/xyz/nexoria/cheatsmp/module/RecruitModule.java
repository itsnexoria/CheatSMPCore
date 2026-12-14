package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.Text;

/** A new player names who invited them; both are paid once the newcomer has actually played. */
public final class RecruitModule {
    private final CheatSMPPlugin plugin;

    public RecruitModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private static long minutes(Player p) {
        return p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 1200;
    }

    public void claim(Player p, Player by) {
        var c = plugin.cfg("social");
        var a = p.getAddress();
        var b = by.getAddress();
        if (p.equals(by) || minutes(p) > c.getLong("recruit.claim-within-minutes") || minutes(by) < c.getLong("recruit.required-minutes")
                || a == null || b == null || a.getAddress().equals(b.getAddress())) {
            Text.send(plugin, p, "busy");
            return;
        }
        String recruit = p.getUniqueId().toString(), recruiter = by.getUniqueId().toString();
        plugin.db.then(plugin.db.call(conn -> {
            int count = Database.query(conn, "SELECT COUNT(*) FROM recruits WHERE recruiter = ?", r -> r.getInt(1), recruiter).get(0);
            boolean taken = !Database.query(conn, "SELECT 1 FROM recruits WHERE recruit = ?", r -> 1, recruit).isEmpty();
            if (taken || count >= c.getInt("recruit.max-recruits")) return false;
            Database.exec(conn, "INSERT INTO recruits (recruit,recruiter,paid) VALUES (?,?,0)", recruit, recruiter);
            return true;
        }), ok -> Text.send(plugin, p, ok ? "recruit-set" : "busy", "minutes", c.getLong("recruit.required-minutes")),
                () -> Text.send(plugin, p, "db-error"));
    }

    public void tick() {
        if (!plugin.enabled("recruit") || !plugin.hooks.hasEconomy()) return;
        var c = plugin.cfg("social");
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (minutes(p) < c.getLong("recruit.required-minutes") || p.getPersistentDataContainer().has(new NamespacedKey(plugin, "recruit_done"))) continue;
            String id = p.getUniqueId().toString();
            plugin.db.then(plugin.db.call(conn -> {
                // flips paid exactly once
                if (Database.exec(conn, "UPDATE recruits SET paid = 1 WHERE recruit = ? AND paid = 0", id) != 1) return "";
                return Database.query(conn, "SELECT recruiter FROM recruits WHERE recruit = ?", r -> r.getString(1), id).get(0);
            }), recruiter -> {
                if (recruiter.isEmpty()) return;
                p.getPersistentDataContainer().set(new NamespacedKey(plugin, "recruit_done"), PersistentDataType.BYTE, (byte) 1);
                var by = Bukkit.getOfflinePlayer(java.util.UUID.fromString(recruiter));
                plugin.hooks.deposit(by, c.getDouble("recruit.recruiter-money"));
                plugin.hooks.deposit(p, c.getDouble("recruit.recruit-money"));
                Text.send(plugin, p, "recruit-paid", "money", c.getDouble("recruit.recruit-money"), "player", by.getName());
                if (by.getPlayer() != null) {
                    Text.send(plugin, by.getPlayer(), "recruit-paid", "money", c.getDouble("recruit.recruiter-money"), "player", p.getName());
                }
            }, () -> {});
        }
    }
}
