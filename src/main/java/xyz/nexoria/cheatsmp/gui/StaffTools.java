package xyz.nexoria.cheatsmp.gui;

import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

/** Screens for staff notes, the staff report queue, and a player's own report status. */
public final class StaffTools {
    private record Note(long id, String staff, long at, String text) {}
    private record Report(String id, String reporter, String target, String reason, String status, String outcome, long at) {}

    private static final int PER_PAGE = 28;
    private final CheatSMPPlugin plugin;

    public StaffTools(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private static int slot(int index) {
        return 10 + index + (index / 7) * 2;
    }

    /** Player-written text is shown as plain text, never as formatting. */
    private static String safe(String text) {
        return MiniMessage.miniMessage().escapeTags(text);
    }

    private static List<String> wrap(String text) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : safe(text).split(" ")) {
            if (line.length() + word.length() > 34 && line.length() > 0) {
                lines.add("<white>" + line);
                line.setLength(0);
            }
            if (line.length() > 0) line.append(' ');
            line.append(word);
        }
        if (line.length() > 0) lines.add("<white>" + line);
        return lines;
    }

    private static String ago(long at) {
        long s = Math.max(0, (System.currentTimeMillis() - at) / 1000);
        if (s < 60) return s + "s ago";
        if (s < 3600) return s / 60 + "m ago";
        if (s < 86_400) return s / 3600 + "h ago";
        return s / 86_400 + "d ago";
    }

    // ---- staff notes ----

    public void notes(Player staff, UUID uuid, String name, int page) {
        plugin.db.then(plugin.db.call(c -> Database.query(c, "SELECT id, staff, at, note FROM mod_notes WHERE uuid = ? ORDER BY at DESC LIMIT 200",
                r -> new Note(r.getLong(1), r.getString(2), r.getLong(3), r.getString(4)), uuid.toString())), list -> {
            if (!staff.isOnline()) return;
            Gui.Page menu = plugin.gui.page("Notes: " + name, 6);
            int pages = Math.max(1, (list.size() + PER_PAGE - 1) / PER_PAGE), current = Math.max(0, Math.min(page, pages - 1));
            menu.set(4, Gui.icon(Material.PAPER, "<gold><bold>" + name, list.size() + " note(s)", "Only staff can see these"));
            if (list.isEmpty()) menu.set(22, Gui.icon(Material.BARRIER, "<gray>No notes yet"));
            for (int i = 0; i < PER_PAGE && current * PER_PAGE + i < list.size(); i++) {
                Note n = list.get(current * PER_PAGE + i);
                List<String> lore = new ArrayList<>();
                lore.add("By <white>" + safe(n.staff()) + " <dark_gray>" + ago(n.at()));
                lore.add("");
                lore.addAll(wrap(n.text()));
                lore.add("");
                lore.add("<red>▸ Right-click to delete");
                menu.button(slot(i), Gui.icon(Material.PAPER, "<yellow>Note #" + n.id(), lore.toArray(String[]::new)), c -> {
                    if (!c.isRightClick() || !staff.hasPermission("cheatsmp.admin.note")) return;
                    plugin.notes.command(staff, new String[]{"delete", String.valueOf(n.id())});
                    Bukkit.getScheduler().runTaskLater(plugin, () -> notes(staff, uuid, name, current), 10L);
                });
            }
            if (current > 0) menu.button(45, Gui.previous(), c -> notes(staff, uuid, name, current - 1));
            menu.button(47, Gui.icon(Material.WRITABLE_BOOK, "<green>Add a note", "Type it in chat", "<yellow>▸ Click, then press Enter"), c -> {
                staff.closeInventory();
                staff.sendMessage(Text.mini("<gray>Click here and finish the note: <yellow>/note " + name + " ...")
                        .clickEvent(ClickEvent.suggestCommand("/note " + name + " ")));
            });
            menu.button(49, Gui.back(), c -> plugin.staffMenu.player(staff, name));
            if (current + 1 < pages) menu.button(53, Gui.next(), c -> notes(staff, uuid, name, current + 1));
            plugin.gui.show(staff, menu);
        }, () -> Text.send(plugin, staff, "db-error"));
    }

    // ---- staff report queue ----

    public void reports(Player staff, int page) {
        if (!staff.hasPermission("cheatsmp.admin.reports")) { Text.send(plugin, staff, "no-permission"); return; }
        plugin.db.then(plugin.db.call(c -> Database.query(c, "SELECT id, reporter, target, reason, status, outcome, at FROM reports WHERE status <> 'closed' ORDER BY at DESC LIMIT 200",
                r -> new Report(r.getString(1), r.getString(2), r.getString(3), r.getString(4), r.getString(5), r.getString(6), r.getLong(7)))), list -> {
            if (!staff.isOnline()) return;
            Gui.Page menu = plugin.gui.page("Reports", 6);
            int pages = Math.max(1, (list.size() + PER_PAGE - 1) / PER_PAGE), current = Math.max(0, Math.min(page, pages - 1));
            menu.set(4, Gui.icon(Material.BELL, "<gold><bold>Open reports", list.size() + " waiting"));
            if (list.isEmpty()) menu.set(22, Gui.icon(Material.LIME_DYE, "<green>Nothing to review"));
            for (int i = 0; i < PER_PAGE && current * PER_PAGE + i < list.size(); i++) {
                Report r = list.get(current * PER_PAGE + i);
                boolean reviewing = r.status().equals("reviewing");
                List<String> lore = new ArrayList<>();
                lore.add("From <white>" + safe(r.reporter()) + " <dark_gray>" + ago(r.at()));
                lore.add("Status <white>" + r.status());
                lore.add("");
                lore.addAll(wrap(r.reason()));
                lore.add("");
                lore.add("<yellow>▸ Left-click: mark as reviewing");
                lore.add("<green>Right-click: close as resolved");
                lore.add("<red>Shift-right-click: delete");
                menu.button(slot(i), Gui.icon(reviewing ? Material.SPYGLASS : Material.PAPER, "<red>#" + r.id() + " <white>" + safe(r.target()), lore.toArray(String[]::new)), c -> {
                    if (c.isShiftClick() && c.isRightClick()) plugin.staff.reports(staff, new String[]{"reports", "delete", r.id()});
                    else if (c.isRightClick()) plugin.staff.reports(staff, new String[]{"reports", "close", r.id(), "Resolved by staff"});
                    else plugin.staff.reports(staff, new String[]{"reports", "review", r.id()});
                    Bukkit.getScheduler().runTaskLater(plugin, () -> reports(staff, current), 10L);
                });
            }
            if (current > 0) menu.button(45, Gui.previous(), c -> reports(staff, current - 1));
            menu.button(49, Gui.back(), c -> plugin.staffMenu.open(staff, 0));
            if (current + 1 < pages) menu.button(53, Gui.next(), c -> reports(staff, current + 1));
            plugin.gui.show(staff, menu);
        }, () -> Text.send(plugin, staff, "db-error"));
    }

    // ---- a player's own reports ----

    public void myReports(Player p) {
        plugin.db.then(plugin.db.call(c -> Database.query(c, "SELECT id, reporter, target, reason, status, outcome, at FROM reports WHERE reporter = ? ORDER BY at DESC LIMIT 28",
                r -> new Report(r.getString(1), r.getString(2), r.getString(3), r.getString(4), r.getString(5), r.getString(6), r.getLong(7)), p.getName())), list -> {
            if (!p.isOnline()) return;
            Gui.Page menu = plugin.gui.page("My reports", 6);
            menu.set(4, Gui.icon(Material.BELL, "<gold><bold>Your reports", "Staff replies show up here"));
            if (list.isEmpty()) menu.set(22, Gui.icon(Material.BARRIER, "<gray>No reports yet"));
            for (int i = 0; i < list.size(); i++) {
                Report r = list.get(i);
                Material icon = r.status().equals("closed") ? Material.LIME_DYE : r.status().equals("reviewing") ? Material.SPYGLASS : Material.CLOCK;
                String state = r.status().equals("closed") ? "<green>Closed" : r.status().equals("reviewing") ? "<yellow>Being reviewed" : "<gray>Waiting for staff";
                List<String> lore = new ArrayList<>();
                lore.add(state + " <dark_gray>" + ago(r.at()));
                lore.add("");
                lore.addAll(wrap(r.reason()));
                if (!r.outcome().isEmpty()) {
                    lore.add("");
                    lore.add("<gold>Staff said:");
                    lore.addAll(wrap(r.outcome()));
                }
                menu.set(slot(i), Gui.icon(icon, "<white>" + safe(r.target()) + " <dark_gray>#" + r.id(), lore.toArray(String[]::new)));
            }
            if (plugin.enabled("reports")) menu.button(47, Gui.icon(Material.WRITABLE_BOOK, "<green>New report", "Report another player"), c -> plugin.hub.report(p));
            menu.button(49, Gui.back(), c -> plugin.hub.main(p));
            plugin.gui.show(p, menu);
        }, () -> Text.send(plugin, p, "db-error"));
    }
}
