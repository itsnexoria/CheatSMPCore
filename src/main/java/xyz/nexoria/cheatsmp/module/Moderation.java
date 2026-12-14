package xyz.nexoria.cheatsmp.module;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.Text;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** Mutes, warnings and bans with history. Mutes are cached for the chat thread. */
public final class Moderation implements Listener {
    private record Entry(String type, String reason, String staff, long created, long expires, int active) {}
    private record Mute(long expires, String reason) {}

    private static final Set<String> CHAT_COMMANDS = Set.of("msg", "tell", "w", "r", "reply", "me", "say", "tc", "teammsg", "tm", "whisper", "pm");
    private final CheatSMPPlugin plugin;
    private final Map<UUID, Mute> mutes = new ConcurrentHashMap<>();

    public Moderation(CheatSMPPlugin plugin) throws Exception {
        this.plugin = plugin;
        plugin.db.call(c -> Database.query(c, "SELECT uuid, expires, reason FROM punishments WHERE type = 'mute' AND active = 1",
                        r -> Map.entry(UUID.fromString(r.getString(1)), new Mute(r.getLong(2), r.getString(3)))))
                .get(10, TimeUnit.SECONDS).forEach(e -> mutes.put(e.getKey(), e.getValue()));
    }

    private static String left(long expires) {
        if (expires == 0) return "permanent";
        long s = Math.max(0, (expires - System.currentTimeMillis()) / 1000);
        return s >= 3600 ? Text.duration(s) : (s / 60 + 1) + "m";
    }

    /** type is warn, mute or ban; duration 0 is permanent. */
    public void punish(CommandSender staff, String type, String target, long duration, String reason) {
        Player online = Bukkit.getPlayerExact(target);
        if (online != null && online.hasPermission("cheatsmp.admin.exempt")) { Text.send(plugin, staff, "no-permission"); return; }
        String text = reason.length() > 200 ? reason.substring(0, 200) : reason;
        plugin.data.find(target, d -> {
            if (d == null) { Text.send(plugin, staff, "unknown-player"); return; }
            long now = System.currentTimeMillis(), expires = duration == 0 || type.equals("warn") ? 0 : now + duration;
            String id = d.uuid.toString(), by = staff.getName(), name = d.name;
            plugin.db.then(plugin.db.call(c -> {
                if (!type.equals("warn")) Database.exec(c, "UPDATE punishments SET active = 0 WHERE uuid = ? AND type = ?", id, type);
                Database.exec(c, "INSERT INTO punishments (id,uuid,name,type,reason,staff,created,expires,active) VALUES (?,?,?,?,?,?,?,?,?)",
                        UUID.randomUUID().toString(), id, name, type, text, by, now, expires, type.equals("warn") ? 0 : 1);
                return true;
            }), ok -> {
                Player p = Bukkit.getPlayer(d.uuid);
                if (type.equals("mute")) mutes.put(d.uuid, new Mute(expires, text));
                if (p != null && type.equals("warn")) Text.send(plugin, p, "warned", "reason", text);
                if (p != null && type.equals("mute")) Text.send(plugin, p, "muted", "reason", text, "left", left(expires));
                if (p != null && type.equals("ban")) p.kick(Text.msg(plugin, "banned", "reason", text, "left", left(expires)));
                plugin.staff.alert("punished", "staff", by, "type", type, "player", name, "left", type.equals("warn") ? "-" : left(expires), "reason", text);
                Text.send(plugin, staff, "done");
                plugin.audit(by + " " + type + " " + name + " " + text);
            }, () -> Text.send(plugin, staff, "db-error"));
        });
    }

    public void lift(CommandSender staff, String type, String target) {
        plugin.data.find(target, d -> {
            if (d == null) { Text.send(plugin, staff, "unknown-player"); return; }
            plugin.db.then(plugin.db.update("UPDATE punishments SET active = 0 WHERE uuid = ? AND type = ? AND active = 1", d.uuid.toString(), type), rows -> {
                if (type.equals("mute")) mutes.remove(d.uuid);
                Text.send(plugin, staff, rows > 0 ? "done" : "not-punished");
                plugin.audit(staff.getName() + " un" + type + " " + d.name);
            }, () -> Text.send(plugin, staff, "db-error"));
        });
    }

    public void history(CommandSender staff, String target) {
        plugin.data.find(target, d -> {
            if (d == null) { Text.send(plugin, staff, "unknown-player"); return; }
            plugin.db.then(plugin.db.call(c -> Database.query(c,
                    "SELECT type, reason, staff, created, expires, active FROM punishments WHERE uuid = ? ORDER BY created DESC LIMIT 15",
                    r -> new Entry(r.getString(1), r.getString(2), r.getString(3), r.getLong(4), r.getLong(5), r.getInt(6)), d.uuid.toString())), list -> {
                if (list.isEmpty()) staff.sendMessage(Component.text("Clean record."));
                for (Entry e : list) {
                    boolean live = e.active == 1 && (e.expires == 0 || e.expires > System.currentTimeMillis());
                    staff.sendMessage(Component.text(Instant.ofEpochMilli(e.created).toString().substring(0, 10) + " " + e.type
                            + (live ? " (active)" : "") + " by " + e.staff + ": " + e.reason));
                }
            }, () -> Text.send(plugin, staff, "db-error"));
        });
    }

    private Mute muted(UUID id) {
        if (!plugin.enabled("moderation")) return null;
        Mute m = mutes.get(id);
        if (m == null || m.expires == 0 || m.expires > System.currentTimeMillis()) return m;
        mutes.remove(id);
        return null;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        Mute m = muted(e.getPlayer().getUniqueId());
        if (m == null) return;
        e.setCancelled(true);
        Text.send(plugin, e.getPlayer(), "muted", "reason", m.reason, "left", left(m.expires));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Mute m = muted(e.getPlayer().getUniqueId());
        if (m == null) return;
        String label = e.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        if (!CHAT_COMMANDS.contains(label.substring(label.indexOf(':') + 1))) return;
        e.setCancelled(true);
        Text.send(plugin, e.getPlayer(), "muted", "reason", m.reason, "left", left(m.expires));
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        if (!plugin.enabled("moderation") || e.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) return;
        try {
            var bans = plugin.db.call(c -> Database.query(c,
                    "SELECT reason, expires FROM punishments WHERE uuid = ? AND type = 'ban' AND active = 1 AND (expires = 0 OR expires > ?)",
                    r -> new Mute(r.getLong(2), r.getString(1)), e.getUniqueId().toString(), System.currentTimeMillis())).get(10, TimeUnit.SECONDS);
            if (!bans.isEmpty()) {
                e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED,
                        Text.msg(plugin, "banned", "reason", bans.get(0).reason, "left", left(bans.get(0).expires)));
            }
        } catch (Exception ex) {
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, Text.msg(plugin, "loading-failed"));
        }
    }
}
