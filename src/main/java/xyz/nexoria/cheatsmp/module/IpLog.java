package xyz.nexoria.cheatsmp.module;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.IpHash;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;

/** Remembers a salted hash of each player's address so staff can find accounts that share one. */
public final class IpLog implements Listener {
    public record Alt(UUID uuid, String name, long lastSeen) {}

    private final CheatSMPPlugin plugin;
    private final String salt;

    public IpLog(CheatSMPPlugin plugin) {
        this.plugin = plugin;
        this.salt = loadSalt();
        long days = plugin.cfg("features").getLong("alts.retention-days", 90);
        if (days > 0) plugin.db.update("DELETE FROM ip_log WHERE last_seen < ?", System.currentTimeMillis() - days * 86_400_000L);
    }

    private String loadSalt() {
        File file = new File(plugin.getDataFolder(), "ip.salt");
        try {
            if (!file.exists()) {
                byte[] bytes = new byte[32];
                new SecureRandom().nextBytes(bytes);
                Files.writeString(file.toPath(), HexFormat.of().formatHex(bytes));
            }
            return Files.readString(file.toPath()).trim();
        } catch (IOException e) {
            plugin.getLogger().log(Level.WARNING, "Could not read or write ip.salt; alt tracking is off", e);
            return null;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (salt == null || !plugin.enabled("alts") || p.getAddress() == null) return;
        String hash = IpHash.of(salt, p.getAddress().getAddress().getHostAddress());
        plugin.db.update("REPLACE INTO ip_log (uuid, hash, name, last_seen) VALUES (?,?,?,?)",
                p.getUniqueId().toString(), hash, p.getName(), System.currentTimeMillis());
    }

    /** Other accounts that have logged in from an address this player used. */
    public void alts(UUID uuid, Consumer<List<Alt>> done, Runnable failed) {
        plugin.db.then(plugin.db.call(c -> Database.query(c,
                "SELECT b.uuid, b.name, MAX(b.last_seen) FROM ip_log a JOIN ip_log b ON a.hash = b.hash WHERE a.uuid = ? AND b.uuid <> ? "
                        + "GROUP BY b.uuid, b.name ORDER BY MAX(b.last_seen) DESC LIMIT 28",
                r -> new Alt(UUID.fromString(r.getString(1)), r.getString(2), r.getLong(3)), uuid.toString(), uuid.toString())), done, failed);
    }
}
