package xyz.nexoria.cheatsmp.module;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.Text;

import java.time.Instant;
import java.util.*;

/** Vanish, freeze, reports and death-inventory rollback. */
public final class StaffModule implements Listener {
    private record Death(String id, long at, String items, int restored) {}

    private final CheatSMPPlugin plugin;
    private final Set<UUID> vanished = new HashSet<>(), frozen = new HashSet<>();
    private final Map<UUID, Long> reportCooldown = new HashMap<>();

    public StaffModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
        long cutoff = System.currentTimeMillis() - plugin.cfg("more").getLong("rollback-keep-days", 14) * 86_400_000L;
        plugin.db.update("DELETE FROM deaths WHERE at < ?", cutoff);
    }

    public boolean vanished(Player p) {
        return vanished.contains(p.getUniqueId());
    }

    public boolean frozen(Player p) {
        return frozen.contains(p.getUniqueId());
    }

    private void apply(Player staff, boolean hide) {
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (hide && !other.hasPermission("cheatsmp.admin.vanish")) other.hidePlayer(plugin, staff);
            else other.showPlayer(plugin, staff);
        }
    }

    public void toggleVanish(Player p) {
        boolean hide = !vanished.remove(p.getUniqueId());
        if (hide) vanished.add(p.getUniqueId());
        apply(p, hide);
        p.sendMessage(Component.text("Vanish " + (hide ? "on" : "off")));
        plugin.audit(p.getName() + " vanish " + hide);
    }

    public void toggleFreeze(CommandSender by, Player target) {
        boolean on = !frozen.remove(target.getUniqueId());
        if (on) {
            frozen.add(target.getUniqueId());
            Text.send(plugin, target, "frozen");
        }
        by.sendMessage(Component.text(target.getName() + (on ? " frozen" : " unfrozen")));
        plugin.audit(by.getName() + " freeze " + on + " " + target.getName());
    }

    public void alert(String key, Object... pairs) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission("cheatsmp.admin.alerts")) Text.send(plugin, p, key, pairs);
        }
    }

    public void report(Player from, String target, String reason) {
        long now = System.currentTimeMillis();
        if (now < reportCooldown.getOrDefault(from.getUniqueId(), 0L) || !target.matches("\\w{3,16}")) { Text.send(plugin, from, "busy"); return; }
        reportCooldown.put(from.getUniqueId(), now + plugin.cfg("more").getLong("report-cooldown-seconds") * 1000);
        String text = reason.length() > 200 ? reason.substring(0, 200) : reason;
        plugin.db.then(plugin.db.update("INSERT INTO reports (id,at,reporter,target,reason) VALUES (?,?,?,?,?)",
                UUID.randomUUID().toString().substring(0, 8), now, from.getName(), target, text), rows -> {
            Text.send(plugin, from, "report-sent");
            alert("report-alert", "player", from.getName(), "target", target, "reason", text);
        }, () -> Text.send(plugin, from, "db-error"));
    }

    /** /csm reports | review <id> | close <id> [outcome] | delete <id>. The reporter is told about each change. */
    public void reports(CommandSender s, String[] a) {
        if (a.length == 3 && a[1].equalsIgnoreCase("delete")) {
            plugin.db.then(plugin.db.update("DELETE FROM reports WHERE id = ?", a[2]), rows -> Text.send(plugin, s, "done"), () -> Text.send(plugin, s, "db-error"));
            return;
        }
        if (a.length >= 3 && (a[1].equalsIgnoreCase("close") || a[1].equalsIgnoreCase("review"))) {
            boolean close = a[1].equalsIgnoreCase("close");
            String id = a[2];
            String outcome = a.length > 3 ? String.join(" ", java.util.Arrays.copyOfRange(a, 3, a.length)) : "";
            String text = outcome.length() > 200 ? outcome.substring(0, 200) : outcome;
            plugin.db.then(plugin.db.call(c -> {
                String reporter = Database.query(c, "SELECT reporter FROM reports WHERE id = ?", r -> r.getString(1), id).stream().findFirst().orElse("");
                if (!reporter.isEmpty()) {
                    Database.exec(c, "UPDATE reports SET status = ?, handler = ?, handled = ?, outcome = ?, notified = 0 WHERE id = ?",
                            close ? "closed" : "reviewing", s.getName(), System.currentTimeMillis(), text, id);
                }
                return reporter;
            }), reporter -> {
                if (reporter.isEmpty()) { Text.send(plugin, s, "busy"); return; }
                Text.send(plugin, s, "done");
                plugin.audit(s.getName() + " report " + a[1].toLowerCase() + " " + id);
                Player online = Bukkit.getPlayerExact(reporter);
                if (online != null) deliverReportUpdates(online);
            }, () -> Text.send(plugin, s, "db-error"));
            return;
        }
        if (s instanceof Player staff && plugin.enabled("gui")) {
            plugin.staffTools.reports(staff, 0);
            return;
        }
        plugin.db.then(plugin.db.call(c -> Database.query(c, "SELECT id, reporter, target, reason, status FROM reports WHERE status <> 'closed' ORDER BY at DESC LIMIT 15",
                r -> r.getString(1) + " [" + r.getString(5) + "] " + r.getString(2) + " -> " + r.getString(3) + ": " + r.getString(4))), lines -> {
            if (lines.isEmpty()) s.sendMessage(Component.text("No open reports."));
            lines.forEach(line -> s.sendMessage(Component.text(line)));
            if (!lines.isEmpty()) s.sendMessage(Component.text("/csm reports review|close <id> [outcome] | delete <id>"));
        }, () -> Text.send(plugin, s, "db-error"));
    }

    /** Tells a reporter about reports staff reviewed or closed since they last heard. */
    public void deliverReportUpdates(Player p) {
        plugin.db.then(plugin.db.call(c -> {
            java.util.List<String[]> rows = Database.query(c, "SELECT target, status, outcome FROM reports WHERE reporter = ? AND notified = 0",
                    r -> new String[]{r.getString(1), r.getString(2), r.getString(3)}, p.getName());
            if (!rows.isEmpty()) Database.exec(c, "UPDATE reports SET notified = 1 WHERE reporter = ? AND notified = 0", p.getName());
            return rows;
        }), rows -> {
            if (!p.isOnline()) return;
            for (String[] r : rows) Text.send(plugin, p, "report-update", "target", r[0], "status", r[1], "outcome", r[2].isEmpty() ? "" : ": " + r[2]);
        }, () -> {});
    }

    /** /report status */
    public void myReports(Player p) {
        plugin.db.then(plugin.db.call(c -> Database.query(c, "SELECT id, target, status, outcome FROM reports WHERE reporter = ? ORDER BY at DESC LIMIT 5",
                r -> new String[]{r.getString(1), r.getString(2), r.getString(3), r.getString(4)}, p.getName())), rows -> {
            if (!p.isOnline()) return;
            if (rows.isEmpty()) Text.send(plugin, p, "report-none");
            for (String[] r : rows) Text.send(plugin, p, "report-line", "id", r[0], "target", r[1], "status", r[2], "outcome", r[3].isEmpty() ? "" : ": " + r[3]);
        }, () -> Text.send(plugin, p, "db-error"));
    }

    /** /csm rollback <player> lists deaths; with a number it restores that one, once. */
    public void rollback(CommandSender s, String[] a) {
        Player target = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : null;
        if (target == null) { Text.send(plugin, s, "unknown-player"); return; }
        plugin.db.then(plugin.db.call(c -> Database.query(c, "SELECT id, at, items, restored FROM deaths WHERE uuid = ? ORDER BY at DESC LIMIT 5",
                r -> new Death(r.getString(1), r.getLong(2), r.getString(3), r.getInt(4)), target.getUniqueId().toString())), deaths -> {
            if (a.length < 3) {
                if (deaths.isEmpty()) s.sendMessage(Component.text("No saved deaths."));
                for (int i = 0; i < deaths.size(); i++) {
                    s.sendMessage(Component.text((i + 1) + ". " + Instant.ofEpochMilli(deaths.get(i).at) + (deaths.get(i).restored == 1 ? " (restored)" : "")));
                }
                return;
            }
            int n;
            try { n = Integer.parseInt(a[2]); }
            catch (NumberFormatException e) { return; }
            if (n < 1 || n > deaths.size()) return;
            Death death = deaths.get(n - 1);
            // the conditional update makes a second restore impossible
            plugin.db.then(plugin.db.update("UPDATE deaths SET restored = 1 WHERE id = ? AND restored = 0", death.id), rows -> {
                if (rows != 1 || Bukkit.getPlayer(target.getUniqueId()) != target || target.isDead()) {
                    if (rows == 1) plugin.db.update("UPDATE deaths SET restored = 0 WHERE id = ?", death.id);
                    s.sendMessage(Component.text("Already restored or player unavailable."));
                    return;
                }
                for (ItemStack item : ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(death.items))) {
                    if (item == null || item.isEmpty()) continue;
                    target.getInventory().addItem(item).values().forEach(left -> target.getWorld().dropItem(target.getLocation(), left));
                }
                plugin.audit(s.getName() + " rollback " + target.getName() + " " + death.id);
                Text.send(plugin, s, "done");
            }, () -> Text.send(plugin, s, "db-error"));
        }, () -> Text.send(plugin, s, "db-error"));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        ItemStack[] contents = e.getPlayer().getInventory().getContents();
        if (e.getKeepInventory() || Arrays.stream(contents).allMatch(i -> i == null || i.isEmpty())) return;
        String data = Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(contents));
        plugin.db.update("INSERT INTO deaths (id,uuid,at,items,restored) VALUES (?,?,?,?,0)",
                UUID.randomUUID().toString(), e.getPlayer().getUniqueId().toString(), System.currentTimeMillis(), data);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        for (UUID id : vanished) {
            Player staff = Bukkit.getPlayer(id);
            if (staff != null && !e.getPlayer().hasPermission("cheatsmp.admin.vanish")) e.getPlayer().hidePlayer(plugin, staff);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        vanished.remove(p.getUniqueId());
        if (frozen.remove(p.getUniqueId())) alert("freeze-quit", "player", p.getName());
    }

    private void block(Player p, Cancellable e) {
        if (frozen(p)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (e.hasChangedPosition()) block(e.getPlayer(), e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        block(e.getPlayer(), e);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (frozen(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        block(e.getPlayer(), e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        block(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && (frozen(p) || vanished(p))) e.setCancelled(true);
        else if (e.getDamageSource().getCausingEntity() instanceof Player a && (frozen(a) || vanished(a))) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && (frozen(p) || vanished(p))) e.setCancelled(true);
    }
}
