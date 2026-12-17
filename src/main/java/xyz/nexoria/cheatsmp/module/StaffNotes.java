package xyz.nexoria.cheatsmp.module;

import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.Text;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Locale;

/** Private staff notes. They are never shown to players and are separate from punishment history. */
public final class StaffNotes {
    private record Note(long id, String staff, long at, String text) {}

    private final CheatSMPPlugin plugin;

    public StaffNotes(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    /** /note <player> [text...] or /note delete <id> */
    public void command(CommandSender s, String[] a) {
        if (a.length == 2 && a[0].equalsIgnoreCase("delete") && a[1].matches("\\d{1,18}")) {
            plugin.db.then(plugin.db.update("DELETE FROM mod_notes WHERE id = ?", Long.parseLong(a[1])),
                    rows -> Text.send(plugin, s, rows > 0 ? "done" : "busy"), () -> Text.send(plugin, s, "db-error"));
            plugin.audit(s.getName() + " note delete " + a[1]);
            return;
        }
        if (a.length == 0) {
            Text.send(plugin, s, "usage", "text", "/cnote <player> [text] | /cnote delete <id>");
            return;
        }
        plugin.data.find(a[0], d -> {
            if (d == null) { Text.send(plugin, s, "unknown-player"); return; }
            if (a.length > 1) {
                String text = String.join(" ", Arrays.copyOfRange(a, 1, a.length));
                if (text.length() > 300) text = text.substring(0, 300);
                plugin.db.then(plugin.db.update("INSERT INTO mod_notes (uuid,name,staff,at,note) VALUES (?,?,?,?,?)",
                        d.uuid.toString(), d.name, s.getName(), System.currentTimeMillis(), text),
                        rows -> Text.send(plugin, s, "note-added"), () -> Text.send(plugin, s, "db-error"));
                plugin.audit(s.getName() + " note " + d.name);
                return;
            }
            if (s instanceof org.bukkit.entity.Player staff && plugin.enabled("gui")) {
                plugin.staffTools.notes(staff, d.uuid, d.name, 0);
                return;
            }
            plugin.db.then(plugin.db.call(c -> Database.query(c, "SELECT id, staff, at, note FROM mod_notes WHERE uuid = ? ORDER BY at DESC LIMIT 15",
                    r -> new Note(r.getLong(1), r.getString(2), r.getLong(3), r.getString(4)), d.uuid.toString())), notes -> {
                if (notes.isEmpty()) Text.send(plugin, s, "note-none", "player", d.name);
                for (Note n : notes) {
                    LocalDate date = java.time.Instant.ofEpochMilli(n.at()).atZone(ZoneOffset.UTC).toLocalDate();
                    s.sendMessage(Text.msg(plugin, "note-line", "id", n.id(), "staff", n.staff(), "date", date, "note", n.text()));
                }
            }, () -> Text.send(plugin, s, "db-error"));
        });
    }
}
