package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

/** Admin-defined circular zones (full height): "safe" blocks PvP, "pvp" overrides newbie protection. */
public final class ZoneModule implements Listener {
    public record Zone(String name, String world, int x, int z, int radius, boolean safe) {
        boolean contains(Location l) {
            double dx = l.getX() - x, dz = l.getZ() - z;
            return l.getWorld().getName().equals(world) && dx * dx + dz * dz <= (double) radius * radius;
        }
    }

    private final CheatSMPPlugin plugin;
    private List<Zone> zones = List.of();
    private final Map<UUID, Zone> current = new HashMap<>();

    public ZoneModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
        load();
    }

    public void load() {
        List<Zone> list = new ArrayList<>();
        ConfigurationSection all = plugin.cfg("locations").getConfigurationSection("zones");
        if (all != null) for (String name : all.getKeys(false)) {
            ConfigurationSection z = all.getConfigurationSection(name);
            if (z == null) continue;
            list.add(new Zone(name, z.getString("world"), z.getInt("x"), z.getInt("z"), z.getInt("radius"), "safe".equals(z.getString("type"))));
        }
        zones = list;
    }

    public List<Zone> all() {
        return zones;
    }

    /** Safe zones win when zones overlap. */
    public Zone at(Location l) {
        if (!plugin.enabled("zones")) return null;
        Zone found = null;
        for (Zone z : zones) {
            if (!z.contains(l)) continue;
            if (z.safe) return z;
            found = z;
        }
        return found;
    }

    public boolean isSafe(Location l) {
        Zone z = at(l);
        return z != null && z.safe;
    }

    public boolean isPvp(Location l) {
        Zone z = at(l);
        return z != null && !z.safe;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim) || !(e.getDamageSource().getCausingEntity() instanceof Player attacker)
                || attacker.equals(victim) || plugin.duels.opponents(victim, attacker)) return;
        if (isSafe(victim.getLocation()) || isSafe(attacker.getLocation())) {
            e.setCancelled(true);
            attacker.sendActionBar(Text.msg(plugin, "safe-zone"));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (e.hasChangedBlock()) guard(e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        guard(e);
    }

    private void guard(PlayerMoveEvent e) {
        if (!zones.isEmpty() && plugin.cfg("zones").getBoolean("block-tagged-entry") && plugin.combat.tagged(e.getPlayer())
                && isSafe(e.getTo()) && !isSafe(e.getFrom())) {
            e.setCancelled(true);
            e.getPlayer().sendActionBar(Text.msg(plugin, "combat-blocked"));
        }
    }

    public void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Zone now = at(p.getLocation());
            Zone before = now == null ? current.remove(p.getUniqueId()) : current.put(p.getUniqueId(), now);
            if (Objects.equals(now, before)) continue;
            if (now == null) p.sendActionBar(Text.msg(plugin, "zone-leave", "zone", before.name));
            else p.sendActionBar(Text.msg(plugin, now.safe ? "zone-enter-safe" : "zone-enter-pvp", "zone", now.name));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        current.remove(e.getPlayer().getUniqueId());
    }
}
