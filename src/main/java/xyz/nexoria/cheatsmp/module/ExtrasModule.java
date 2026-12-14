package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

/** Explosive PvP rules, item cooldowns and the teleport fee. */
public final class ExtrasModule implements Listener {
    private final CheatSMPPlugin plugin;
    private final Map<UUID, Long> teleporting = new HashMap<>();

    public ExtrasModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onExplosiveDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player)) return;
        var c = plugin.cfg("extras");
        boolean crystal = e.getDamageSource().getDirectEntity() instanceof EnderCrystal && c.getBoolean("disable-crystal-damage");
        boolean anchor = e.getDamageSource().getDamageType() == DamageType.BAD_RESPAWN_POINT && c.getBoolean("disable-anchor-damage");
        if (crystal || anchor) e.setCancelled(true);
    }

    private boolean applies(Player p) {
        return plugin.enabled("cooldowns") && (!plugin.cfg("extras").getBoolean("cooldowns.only-in-combat") || plugin.combat.tagged(p));
    }

    private void cooldown(Player p, Material material, String key) {
        int ticks = plugin.cfg("extras").getInt("cooldowns." + key) * 20;
        // next tick, or the vanilla cooldown overwrites it
        if (ticks > 0) Bukkit.getScheduler().runTask(plugin, () -> p.setCooldown(material, ticks));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPearl(ProjectileLaunchEvent e) {
        if (e.getEntity() instanceof EnderPearl pearl && pearl.getShooter() instanceof Player p && applies(p)) {
            cooldown(p, Material.ENDER_PEARL, "ender-pearl-seconds");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent e) {
        Material type = e.getItem().getType();
        if (type != Material.GOLDEN_APPLE && type != Material.ENCHANTED_GOLDEN_APPLE) return;
        Player p = e.getPlayer();
        if (!applies(p)) return;
        if (p.hasCooldown(type)) {
            e.setCancelled(true);
            Text.send(plugin, p, "cooldown");
        } else {
            cooldown(p, type, type == Material.GOLDEN_APPLE ? "golden-apple-seconds" : "enchanted-apple-seconds");
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onTotem(EntityResurrectEvent e) {
        if (e.isCancelled() || !(e.getEntity() instanceof Player p) || !applies(p)) return;
        if (p.hasCooldown(Material.TOTEM_OF_UNDYING)) e.setCancelled(true);
        else cooldown(p, Material.TOTEM_OF_UNDYING, "totem-seconds");
    }

    double fee() {
        return plugin.enabled("sinks") ? plugin.cfg("extras").getDouble("sinks.teleport-fee") : 0;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        String label = e.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        // this plugin's own teleports charge in TravelModule
        var command = Bukkit.getCommandMap().getCommand(label);
        if (command instanceof org.bukkit.command.PluginCommand owned && owned.getPlugin() == plugin) return;
        if (plugin.cfg("extras").getStringList("sinks.teleport-commands").contains(label.substring(label.indexOf(':') + 1))) {
            // long enough for teleport warmups
            teleporting.put(e.getPlayer().getUniqueId(), System.currentTimeMillis() + 30_000);
        }
    }

    private boolean owes(PlayerTeleportEvent e) {
        return (e.getCause() == PlayerTeleportEvent.TeleportCause.COMMAND || e.getCause() == PlayerTeleportEvent.TeleportCause.PLUGIN)
                && teleporting.getOrDefault(e.getPlayer().getUniqueId(), 0L) > System.currentTimeMillis()
                && fee() > 0 && plugin.hooks.hasEconomy();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleportCheck(PlayerTeleportEvent e) {
        if (owes(e) && plugin.hooks.balance(e.getPlayer()) < fee()) {
            e.setCancelled(true);
            Text.send(plugin, e.getPlayer(), "too-poor");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleportCharge(PlayerTeleportEvent e) {
        if (owes(e) && plugin.hooks.withdraw(e.getPlayer(), fee())) {
            teleporting.remove(e.getPlayer().getUniqueId());
            Text.send(plugin, e.getPlayer(), "fee", "amount", fee());
        }
    }
}
