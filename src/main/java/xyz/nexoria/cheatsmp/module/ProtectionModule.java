package xyz.nexoria.cheatsmp.module;

import org.bukkit.NamespacedKey;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.persistence.PersistentDataType;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

/** Newbie protection, stored on the player as a playtime-tick limit. */
public final class ProtectionModule implements Listener {
    private final CheatSMPPlugin plugin;
    private final NamespacedKey key;

    public ProtectionModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "protected_until");
    }

    public boolean isProtected(Player p) {
        Long until = p.getPersistentDataContainer().get(key, PersistentDataType.LONG);
        return plugin.enabled("protection") && until != null && p.getStatistic(Statistic.PLAY_ONE_MINUTE) < until;
    }

    public void end(Player p) {
        if (!isProtected(p)) { Text.send(plugin, p, "protection-none"); return; }
        p.getPersistentDataContainer().remove(key);
        Text.send(plugin, p, "protection-off");
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (!plugin.enabled("protection") || p.hasPlayedBefore()) return;
        long minutes = plugin.cfg("protection").getLong("duration-minutes");
        p.getPersistentDataContainer().set(key, PersistentDataType.LONG, p.getStatistic(Statistic.PLAY_ONE_MINUTE) + minutes * 1200);
        Text.send(plugin, p, "protection-start", "minutes", minutes);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim) || !(e.getDamageSource().getCausingEntity() instanceof Player attacker)
                || attacker.equals(victim) || plugin.zones.isPvp(victim.getLocation())) return;
        String reason = isProtected(attacker) ? "protected-self" : isProtected(victim) ? "protected-other" : null;
        if (reason != null) {
            e.setCancelled(true);
            attacker.sendActionBar(Text.msg(plugin, reason));
        }
    }
}
