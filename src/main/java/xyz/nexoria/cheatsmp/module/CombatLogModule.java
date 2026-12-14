package xyz.nexoria.cheatsmp.module;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.logging.Level;

/**
 * A combat logger leaves a body. The inventory is only dropped if the body is killed, and the
 * "wipe on next join" flag is written to disk BEFORE anything drops, so items cannot be duplicated.
 */
public final class CombatLogModule implements Listener {
    private record Body(UUID owner, String name, ItemStack[] items, Chunk chunk, Mannequin entity, long expires) {}

    private final CheatSMPPlugin plugin;
    private final File file;
    private final YamlConfiguration wipes;
    private final Map<UUID, Body> bodies = new HashMap<>(); // by owner

    public CombatLogModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "wipes.yml");
        this.wipes = YamlConfiguration.loadConfiguration(file);
    }

    private boolean persist() {
        try {
            wipes.save(file);
            return true;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not save wipes.yml", e);
            return false;
        }
    }

    public void spawn(Player p, int seconds) {
        Mannequin m = p.getWorld().spawn(p.getLocation(), Mannequin.class, e -> {
            e.setPersistent(false);
            e.setProfile(ResolvableProfile.resolvableProfile(p.getPlayerProfile()));
            e.customName(net.kyori.adventure.text.Component.text(p.getName()));
            e.setCustomNameVisible(true);
        });
        var max = m.getAttribute(Attribute.MAX_HEALTH);
        if (max != null) max.setBaseValue(p.getAttribute(Attribute.MAX_HEALTH).getValue());
        m.setHealth(Math.max(1, Math.min(p.getHealth(), m.getAttribute(Attribute.MAX_HEALTH).getValue())));
        if (m.getEquipment() != null) m.getEquipment().setArmorContents(p.getInventory().getArmorContents());
        ItemStack[] items = Arrays.stream(p.getInventory().getContents()).map(i -> i == null ? null : i.clone()).toArray(ItemStack[]::new);
        Chunk chunk = m.getChunk();
        chunk.addPluginChunkTicket(plugin);
        bodies.put(p.getUniqueId(), new Body(p.getUniqueId(), p.getName(), items, chunk, m, System.currentTimeMillis() + seconds * 1000L));
        Text.broadcast(plugin, "npc-spawn", "player", p.getName(), "seconds", seconds);
    }

    private Body body(org.bukkit.entity.Entity e) {
        return bodies.values().stream().filter(b -> b.entity.equals(e)).findFirst().orElse(null);
    }

    private void discard(Body b) {
        bodies.remove(b.owner);
        if (!b.entity.isDead()) b.entity.remove();
        // another body may share the chunk
        if (bodies.values().stream().noneMatch(o -> o.chunk.equals(b.chunk))) b.chunk.removePluginChunkTicket(plugin);
    }

    public void tick() {
        long now = System.currentTimeMillis();
        for (Body b : List.copyOf(bodies.values())) if (now >= b.expires || !b.entity.isValid()) discard(b);
    }

    public void stopAll() {
        List.copyOf(bodies.values()).forEach(this::discard);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (body(e.getEntity()) != null && plugin.zones.isSafe(e.getEntity().getLocation())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(EntityDeathEvent e) {
        Body b = body(e.getEntity());
        if (b == null) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        wipes.set(b.owner.toString(), true);
        if (persist()) {
            for (ItemStack item : b.items) {
                if (item != null && !item.getType().isAir() && !item.containsEnchantment(Enchantment.VANISHING_CURSE)) {
                    e.getEntity().getWorld().dropItemNaturally(e.getEntity().getLocation(), item);
                }
            }
            if (e.getEntity().getKiller() != null) plugin.stats.creditKill(e.getEntity().getKiller(), b.owner, b.name, null, e.getEntity().getLocation());
            Text.broadcast(plugin, "npc-died", "player", b.name);
        } else {
            wipes.set(b.owner.toString(), null);
        }
        discard(b);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Body b = bodies.get(p.getUniqueId());
        if (b != null) {
            p.setHealth(Math.max(1, Math.min(b.entity.getHealth(), p.getAttribute(Attribute.MAX_HEALTH).getValue())));
            discard(b);
        }
        if (!wipes.getBoolean(p.getUniqueId().toString())) return;
        // next tick, so DataManager has loaded the player and the death counts
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline()) return;
            p.getInventory().clear();
            p.setItemOnCursor(null);
            p.setHealth(0);
            p.saveData();
            wipes.set(p.getUniqueId().toString(), null);
            persist();
        });
    }
}
