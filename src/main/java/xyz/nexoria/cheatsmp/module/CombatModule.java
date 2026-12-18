package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

public final class CombatModule implements Listener {
    private record Tag(long expires, UUID attacker) {}

    private final CheatSMPPlugin plugin;
    private final Map<UUID, Tag> tags = new java.util.concurrent.ConcurrentHashMap<>();

    private record Hit(double damage, long at) {}
    private final Map<UUID, Map<UUID, Hit>> damage = new HashMap<>(); // victim -> attacker

    /** Damage dealt to the victim per attacker inside the assist window. */
    public Map<UUID, Double> damagers(Player victim) {
        long oldest = System.currentTimeMillis() - plugin.cfg("extras").getLong("assists.window-seconds") * 1000;
        Map<UUID, Double> out = new HashMap<>();
        damage.getOrDefault(victim.getUniqueId(), Map.of()).forEach((id, h) -> { if (h.at >= oldest) out.put(id, h.damage); });
        return out;
    }

    public CombatModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean tagged(Player p) {
        Tag t = tags.get(p.getUniqueId());
        return plugin.enabled("combat") && t != null && t.expires > System.currentTimeMillis();
    }

    /** Whole seconds left on the combat tag, or 0 if not tagged. */
    public long remaining(Player p) {
        Tag t = tags.get(p.getUniqueId());
        return t != null && tagged(p) ? Math.max(0, (t.expires - System.currentTimeMillis() + 999) / 1000) : 0;
    }

    public Player lastAttacker(Player p) {
        return tagged(p) ? Bukkit.getPlayer(tags.get(p.getUniqueId()).attacker) : null;
    }

    public void clear(Player p) {
        tags.remove(p.getUniqueId());
        damage.remove(p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        // causing entity covers melee, projectiles, TNT and end crystals
        if (!(e.getEntity() instanceof Player victim) || !(e.getDamageSource().getCausingEntity() instanceof Player attacker)) return;
        if (!plugin.enabled("combat") || attacker.equals(victim) || e.getFinalDamage() <= 0) return;
        if (plugin.duels.inDuel(victim)) return;
        long now = System.currentTimeMillis(), window = plugin.cfg("extras").getLong("assists.window-seconds") * 1000;
        double dealt = Math.min(e.getFinalDamage(), victim.getHealth());
        damage.computeIfAbsent(victim.getUniqueId(), k -> new HashMap<>()).merge(attacker.getUniqueId(), new Hit(dealt, now),
                (old, hit) -> now - old.at > window ? hit : new Hit(old.damage + hit.damage, now));
        tag(victim, attacker);
        tag(attacker, victim);
    }

    private void tag(Player p, Player other) {
        if (p.hasPermission("cheatsmp.combat.bypass")) return;
        if (!tagged(p)) Text.send(plugin, p, "combat-tagged");
        long expires = System.currentTimeMillis() + plugin.cfg("combat").getLong("duration-seconds") * 1000L;
        tags.put(p.getUniqueId(), new Tag(expires, other.getUniqueId()));
    }

    public void tick() {
        if (!plugin.enabled("combat")) tags.clear();
        long now = System.currentTimeMillis();
        tags.entrySet().removeIf(entry -> {
            Player p = Bukkit.getPlayer(entry.getKey());
            if (p == null) return true;
            long left = entry.getValue().expires - now;
            p.sendActionBar(left > 0 ? Text.msg(plugin, "combat-actionbar", "time", (left + 999) / 1000) : Text.msg(plugin, "combat-over"));
            return left <= 0;
        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        var cfg = plugin.cfg("combat");
        if (!cfg.getBoolean("block-teleport") || !tagged(e.getPlayer())) return;
        TeleportCause cause = e.getCause();
        boolean blocked = cause == TeleportCause.COMMAND || cause == TeleportCause.PLUGIN || cause == TeleportCause.SPECTATE
                || (cause == TeleportCause.ENDER_PEARL && !cfg.getBoolean("allow-ender-pearl"))
                || (cause == TeleportCause.CONSUMABLE_EFFECT && !cfg.getBoolean("allow-chorus-fruit"));
        if (blocked) deny(e.getPlayer(), e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent e) {
        if (plugin.cfg("combat").getBoolean("block-portals") && tagged(e.getPlayer())) deny(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (!tagged(e.getPlayer())) return;
        String typed = e.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        String label = typed.substring(typed.indexOf(':') + 1);
        // our own commands are matched by their real name, so /chome is blocked like /home
        var command = Bukkit.getCommandMap().getCommand(typed);
        String name = command instanceof org.bukkit.command.PluginCommand owned && owned.getPlugin() == plugin ? command.getName() : label;
        var blocked = plugin.cfg("combat").getStringList("blocked-commands");
        if (blocked.contains(label) || blocked.contains(name)) deny(e.getPlayer(), e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent e) {
        if (e.isGliding() && e.getEntity() instanceof Player p && tagged(p) && plugin.cfg("combat").getBoolean("block-elytra")) deny(p, e);
    }

    private void deny(Player p, org.bukkit.event.Cancellable event) {
        event.setCancelled(true);
        Text.send(plugin, p, "combat-blocked");
    }

    // LOW so the death is processed before DataManager saves at MONITOR
    @EventHandler(priority = EventPriority.LOW)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        var cfg = plugin.cfg("combat");
        boolean punish = tagged(p) && !Bukkit.isStopping() && switch (e.getReason()) {
            case DISCONNECTED -> true;
            case TIMED_OUT -> cfg.getBoolean("logout.punish-timeout");
            case KICKED, ERRONEOUS_STATE -> cfg.getBoolean("logout.punish-kick");
        };
        if (punish) {
            Text.broadcast(plugin, "combat-logout", "player", p.getName());
            int body = plugin.cfg("extras").getInt("combat-log-npc-seconds");
            if (body > 0 && !p.isDead()) plugin.combatLog.spawn(p, body);
            else if ("kill".equalsIgnoreCase(cfg.getString("logout.punishment")) && !p.isDead()) p.setHealth(0);
            for (String command : cfg.getStringList("logout.commands")) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("{player}", p.getName()));
            }
        }
        clear(p);
    }
}
