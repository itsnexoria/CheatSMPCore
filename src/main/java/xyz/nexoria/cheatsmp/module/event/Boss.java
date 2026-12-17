package xyz.nexoria.cheatsmp.module.event;

import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

final class Boss extends GameEvent {
    private final BossBar bar = bar();
    private final Map<UUID, Double> damage = new HashMap<>();
    private LivingEntity boss;
    private double health;

    Boss(CheatSMPPlugin plugin) {
        super(plugin, "boss", "boss");
    }

    @Override
    String problem() {
        return Bukkit.getWorld(plugin.cfg("locations").getString("boss.world", "")) == null
                ? "the spawn point is not set: stand there and run /csm boss set" : null;
    }

    @Override
    boolean begin() {
        var c = plugin.cfg("locations");
        World world = Bukkit.getWorld(c.getString("boss.world", ""));
        if (world == null) return false;
        Location at = new Location(world, c.getDouble("boss.x"), c.getDouble("boss.y"), c.getDouble("boss.z"));
        EntityType type;
        try {
            type = EntityType.valueOf(config().getString("entity", "WITHER_SKELETON").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (!type.isAlive() || !type.isSpawnable()) return false;
        health = Math.max(1, Math.min(1024, config().getDouble("health")));
        at.getChunk().load();
        boss = (LivingEntity) world.spawnEntity(at, type);
        boss.setPersistent(false);
        boss.setRemoveWhenFarAway(false);
        boss.getChunk().addPluginChunkTicket(plugin);
        set(Attribute.MAX_HEALTH, health);
        boss.setHealth(health);
        set(Attribute.ATTACK_DAMAGE, config().getDouble("damage"));
        set(Attribute.SCALE, config().getDouble("scale", 1));
        boss.customName(Text.mini(config().getString("name", "Boss")));
        boss.setCustomNameVisible(true);
        damage.clear();
        bar.name(boss.customName());
        Text.announce(plugin, "boss-start", "x", at.getBlockX(), "z", at.getBlockZ(), "world", world.getName());
        return true;
    }

    private void set(Attribute attribute, double value) {
        var instance = boss.getAttribute(attribute);
        if (instance != null) instance.setBaseValue(value);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (boss == null || !e.getEntity().equals(boss) || !(e.getDamageSource().getCausingEntity() instanceof Player p)) return;
        damage.merge(p.getUniqueId(), Math.min(e.getFinalDamage(), boss.getHealth()), Double::sum);
    }

    @EventHandler
    public void onDeath(EntityDeathEvent e) {
        if (boss == null || !e.getEntity().equals(boss)) return;
        e.getDrops().clear();
        double needed = health * config().getDouble("min-damage-percent") / 100;
        Player best = null;
        double most = 0;
        for (var entry : damage.entrySet()) {
            Player p = Bukkit.getPlayer(entry.getKey());
            if (p == null || entry.getValue() < needed) continue;
            Rewards.participation(plugin, p, config().getConfigurationSection("reward"));
            plugin.quests.progress(p, "BOSS", 1);
            if (entry.getValue() > most) {
                most = entry.getValue();
                best = p;
            }
        }
        if (best != null) {
            Rewards.give(plugin, best, config().getConfigurationSection("top-damager-reward"));
            Text.announce(plugin, "boss-win", "player", best.getName());
        }
        stop();
    }

    @Override
    void tick() {
        if (!boss.isValid() || seconds >= config().getInt("timeout-seconds")) {
            Text.announce(plugin, "boss-end");
            stop();
            return;
        }
        bar.progress(clamp(boss.getHealth() / health));
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getWorld().equals(boss.getWorld()) && p.getLocation().distanceSquared(boss.getLocation()) < 64 * 64) p.showBossBar(bar);
            else p.hideBossBar(bar);
        }
    }

    @Override
    void cleanup() {
        hide(bar);
        if (boss == null) return;
        boss.getChunk().removePluginChunkTicket(plugin);
        if (!boss.isDead()) boss.remove();
        boss = null;
    }
}
