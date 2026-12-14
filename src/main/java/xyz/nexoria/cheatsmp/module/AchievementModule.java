package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.PlayerData;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.List;

/** Unlocks are stored on the player, so each pays once and survives season resets. */
public final class AchievementModule {
    private final CheatSMPPlugin plugin;

    public AchievementModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private NamespacedKey key(String id) {
        return new NamespacedKey(plugin, "ach_" + id);
    }

    public void check() {
        if (!plugin.enabled("achievements")) return;
        var all = plugin.cfg("achievements");
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = plugin.data.get(p.getUniqueId());
            if (d == null) continue;
            plugin.data.snapshot(p, d);
            for (String id : all.getKeys(false)) {
                Board stat = Board.parse(all.getString(id + ".stat", ""));
                if (stat == null || p.getPersistentDataContainer().has(key(id)) || stat.value(plugin, d) < all.getDouble(id + ".value")) continue;
                p.getPersistentDataContainer().set(key(id), PersistentDataType.BYTE, (byte) 1);
                double money = all.getDouble(id + ".money");
                if (money > 0 && plugin.hooks.hasEconomy()) plugin.hooks.deposit(p, money);
                Text.broadcast(plugin, "achievement", "player", p.getName(), "name", id);
            }
        }
    }

    public List<String> unlocked(Player p) {
        return plugin.cfg("achievements").getKeys(false).stream().filter(id -> p.getPersistentDataContainer().has(key(id))).toList();
    }

    public void select(Player p, String id) {
        NamespacedKey selected = new NamespacedKey(plugin, "title");
        if (id.equals("none")) p.getPersistentDataContainer().remove(selected);
        else if (unlocked(p).contains(id)) p.getPersistentDataContainer().set(selected, PersistentDataType.STRING, id);
        else {
            Text.send(plugin, p, "title-list", "list", String.join(", ", unlocked(p)));
            return;
        }
        Text.send(plugin, p, "title-set");
    }

    /** MiniMessage source of the worn title, or "". */
    public String title(Player p) {
        String id = p.getPersistentDataContainer().get(new NamespacedKey(plugin, "title"), PersistentDataType.STRING);
        return id == null || !plugin.enabled("achievements") ? "" : plugin.cfg("achievements").getString(id + ".title", "");
    }
}
