package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** Mutual allies; read from the database thread by raid tracking. */
public final class AllyModule {
    private final CheatSMPPlugin plugin;
    private final Set<String> pairs = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Set<UUID>> requests = new HashMap<>();

    public AllyModule(CheatSMPPlugin plugin) throws Exception {
        this.plugin = plugin;
        plugin.db.call(c -> Database.query(c, "SELECT a, b FROM allies", r -> r.getString(1) + ":" + r.getString(2)))
                .get(10, TimeUnit.SECONDS).forEach(pairs::add);
    }

    private static String key(UUID a, UUID b) {
        String x = a.toString(), y = b.toString();
        return x.compareTo(y) < 0 ? x + ":" + y : y + ":" + x;
    }

    public boolean allied(UUID a, UUID b) {
        return plugin.teams.same(a, b) || (plugin.enabled("allies") && pairs.contains(key(a, b)));
    }

    public void request(Player from, Player to) {
        if (from.equals(to) || allied(from.getUniqueId(), to.getUniqueId())) { Text.send(plugin, from, "busy"); return; }
        requests.computeIfAbsent(to.getUniqueId(), k -> new HashSet<>()).add(from.getUniqueId());
        Text.send(plugin, to, "ally-request", "player", from.getName());
    }

    public void accept(Player p, Player from) {
        Set<UUID> pending = requests.get(p.getUniqueId());
        if (pending == null || !pending.remove(from.getUniqueId())) { Text.send(plugin, p, "busy"); return; }
        String key = key(p.getUniqueId(), from.getUniqueId());
        String[] ids = key.split(":");
        pairs.add(key);
        plugin.db.update("REPLACE INTO allies (a,b) VALUES (?,?)", ids[0], ids[1]);
        Text.send(plugin, p, "ally-added", "player", from.getName());
        Text.send(plugin, from, "ally-added", "player", p.getName());
    }

    public void remove(Player p, String name) {
        for (String key : pairs) {
            String[] ids = key.split(":");
            String self = p.getUniqueId().toString();
            if (!ids[0].equals(self) && !ids[1].equals(self)) continue;
            UUID other = UUID.fromString(ids[0].equals(self) ? ids[1] : ids[0]);
            if (!name.equalsIgnoreCase(Bukkit.getOfflinePlayer(other).getName())) continue;
            pairs.remove(key);
            plugin.db.update("DELETE FROM allies WHERE a = ? AND b = ?", ids[0], ids[1]);
            Text.send(plugin, p, "ally-removed", "player", name);
            return;
        }
        Text.send(plugin, p, "unknown-player");
    }

    public List<String> names(Player p) {
        String self = p.getUniqueId().toString();
        return pairs.stream().map(k -> k.split(":")).filter(i -> i[0].equals(self) || i[1].equals(self))
                .map(i -> Bukkit.getOfflinePlayer(UUID.fromString(i[0].equals(self) ? i[1] : i[0])).getName()).filter(Objects::nonNull).toList();
    }
}
