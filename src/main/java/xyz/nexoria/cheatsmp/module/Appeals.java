package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.Arrays;
import java.util.List;

/** Players who are muted can ask staff to look again. Staff answer from a menu and the player is told. */
public final class Appeals {
    private final CheatSMPPlugin plugin;

    public Appeals(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    /** /appeal <message...> */
    public void submit(Player p, String[] a) {
        if (a.length == 0) { Text.send(plugin, p, "usage", "text", "/cappeal <why the punishment should be lifted>"); return; }
        String text = String.join(" ", Arrays.copyOf(a, a.length));
        if (text.length() > 300) text = text.substring(0, 300);
        String body = text;
        plugin.db.then(plugin.db.call(c -> {
            int open = Database.query(c, "SELECT id FROM appeals WHERE uuid = ? AND status = 'open'", r -> r.getLong(1), p.getUniqueId().toString()).size();
            if (open > 0) return false;
            Database.exec(c, "INSERT INTO appeals (uuid,name,at,text) VALUES (?,?,?,?)", p.getUniqueId().toString(), p.getName(), System.currentTimeMillis(), body);
            return true;
        }), added -> {
            if (!added) { Text.send(plugin, p, "appeal-open"); return; }
            Text.send(plugin, p, "appeal-sent");
            plugin.staff.alert("appeal-alert", "player", p.getName());
        }, () -> Text.send(plugin, p, "db-error"));
    }

    /** Staff answer. Approving also lifts the mute. */
    public void resolve(CommandSender staff, String id, boolean approve) {
        String outcome = approve ? "Appeal approved" : "Appeal denied";
        plugin.db.then(plugin.db.call(c -> {
            List<String> name = Database.query(c, "SELECT name FROM appeals WHERE id = ? AND status = 'open'", r -> r.getString(1), id);
            if (name.isEmpty()) return "";
            Database.exec(c, "UPDATE appeals SET status = 'closed', handler = ?, outcome = ?, notified = 0 WHERE id = ?", staff.getName(), outcome, id);
            return name.get(0);
        }), name -> {
            if (name.isEmpty()) { Text.send(plugin, staff, "busy"); return; }
            if (approve) Bukkit.dispatchCommand(staff, "cheatsmpcore:unmute " + name);
            plugin.audit(staff.getName() + " appeal " + (approve ? "approved " : "denied ") + name);
            Text.send(plugin, staff, "done");
            Player online = Bukkit.getPlayerExact(name);
            if (online != null) deliver(online);
        }, () -> Text.send(plugin, staff, "db-error"));
    }

    /** Tells a player how their appeal went, once. */
    public void deliver(Player p) {
        plugin.db.then(plugin.db.call(c -> {
            List<String> rows = Database.query(c, "SELECT outcome FROM appeals WHERE uuid = ? AND notified = 0", r -> r.getString(1), p.getUniqueId().toString());
            if (!rows.isEmpty()) Database.exec(c, "UPDATE appeals SET notified = 1 WHERE uuid = ? AND notified = 0", p.getUniqueId().toString());
            return rows;
        }), rows -> {
            if (p.isOnline()) rows.forEach(outcome -> Text.send(plugin, p, "appeal-update", "outcome", outcome));
        }, () -> {});
    }
}
