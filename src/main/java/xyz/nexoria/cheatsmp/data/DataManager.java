package xyz.nexoria.cheatsmp.data;

import org.bukkit.Bukkit;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class DataManager implements Listener {
    private final CheatSMPPlugin plugin;
    private final Map<UUID, PlayerData> cache = new ConcurrentHashMap<>();

    // loaded at pre-login, promoted on join: a duplicate login quits the old session in between
    private final Map<UUID, PlayerData> pending = new ConcurrentHashMap<>();

    public DataManager(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private PlayerData load(UUID uuid, String name) throws Exception {
        PlayerData d = plugin.db.call(c -> Database.query(c, "SELECT * FROM players WHERE uuid = ?", PlayerData::from, uuid.toString())
                .stream().findFirst().orElseGet(() -> new PlayerData(uuid, name))).get(10, TimeUnit.SECONDS);
        d.name = name;
        return d;
    }

    public void loadOnline() throws Exception {
        for (Player p : Bukkit.getOnlinePlayers()) cache.put(p.getUniqueId(), load(p.getUniqueId(), p.getName()));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        if (e.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        try {
            pending.put(e.getUniqueId(), load(e.getUniqueId(), e.getName()));
        } catch (Exception ex) {
            plugin.getLogger().severe("Load failed for " + e.getName() + ": " + ex);
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, Text.msg(plugin, "loading-failed"));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        PlayerData d = pending.remove(e.getPlayer().getUniqueId());
        if (d != null) cache.put(d.uuid, d);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        PlayerData d = cache.remove(e.getPlayer().getUniqueId());
        if (d != null) {
            snapshot(e.getPlayer(), d);
            save(d);
            pending.replace(d.uuid, d);
        }
    }

    public PlayerData get(UUID uuid) {
        return cache.get(uuid);
    }

    public void snapshot(Player p, PlayerData d) {
        d.playtime = p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20L;
        d.survivalBest = Math.max(d.survivalBest, p.getStatistic(Statistic.TIME_SINCE_DEATH) / 20L);
        if (plugin.hooks.hasEconomy()) d.money = plugin.hooks.balance(p);
    }

    public void save(PlayerData d) {
        // row() is captured here, on the main thread
        plugin.db.update("REPLACE INTO players (uuid,name,kills,deaths,streak,best_streak,blocks_mined,playtime,money,raids,bounties_claimed,survival_best,assists,elo) "
                + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)", d.row());
    }

    public void saveAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = cache.get(p.getUniqueId());
            if (d != null) {
                snapshot(p, d);
                save(d);
            }
        }
    }

    /** Online or offline lookup by name; callback gets null if unknown. */
    public void find(String name, Consumer<PlayerData> callback) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null && cache.containsKey(online.getUniqueId())) {
            PlayerData d = cache.get(online.getUniqueId());
            snapshot(online, d);
            callback.accept(d);
            return;
        }
        plugin.db.then(plugin.db.call(c -> Database.query(c, "SELECT * FROM players WHERE LOWER(name) = LOWER(?)", PlayerData::from, name)
                .stream().findFirst().orElse(null)), callback, () -> callback.accept(null));
    }
}
