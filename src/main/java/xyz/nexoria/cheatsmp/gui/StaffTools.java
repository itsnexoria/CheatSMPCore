package xyz.nexoria.cheatsmp.gui;

import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.command.CommandNames;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.AuditTail;
import xyz.nexoria.cheatsmp.util.Text;
import xyz.nexoria.cheatsmp.util.TextWrap;

import java.io.IOException;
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
        return TextWrap.lines(text, 34).stream().map(line -> "<white>" + safe(line)).toList();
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
                staff.sendMessage(Text.mini("<gray>Click here and finish the note: <yellow>/cnote " + name + " ...")
                        .clickEvent(ClickEvent.suggestCommand("/" + CommandNames.label("note") + " " + name + " ")));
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

    // ---- audit log ----

    private static final List<String> AUDIT_FILTERS = Arrays.asList(null, "ban", "mute", "note", "report", "appeal", "bounty", "farm-kill", "large balance", "rapid drops");

    public void audit(Player staff, String text, int page) {
        if (!staff.hasPermission("cheatsmp.admin.audit")) { Text.send(plugin, staff, "no-permission"); return; }
        plugin.db.then(plugin.db.call(c -> {
            try {
                return AuditTail.read(plugin.getDataFolder().toPath().resolve("audit.log"), 200, text);
            } catch (IOException e) {
                return List.<String>of();
            }
        }), list -> {
            if (!staff.isOnline()) return;
            Gui.Page menu = plugin.gui.page("Audit log", 6);
            int pages = Math.max(1, (list.size() + PER_PAGE - 1) / PER_PAGE), current = Math.max(0, Math.min(page, pages - 1));
            menu.set(4, Gui.icon(Material.WRITABLE_BOOK, "<gold><bold>Audit log", "Newest first", text == null ? "Showing everything" : "Matching <white>" + safe(text)));
            if (list.isEmpty()) menu.set(22, Gui.icon(Material.BARRIER, "<gray>Nothing matches"));
            for (int i = 0; i < PER_PAGE && current * PER_PAGE + i < list.size(); i++) {
                String line = list.get(current * PER_PAGE + i);
                int space = line.indexOf(' ');
                String when = space > 0 ? line.substring(0, space) : "";
                String rest = space > 0 ? line.substring(space + 1) : line;
                String shortTime = when.length() >= 19 ? when.substring(5, 10) + " " + when.substring(11, 19) : when;
                menu.set(slot(i), Gui.icon(Material.PAPER, "<yellow>" + safe(shortTime), wrap(rest).toArray(String[]::new)));
            }
            int index = AUDIT_FILTERS.indexOf(text);
            if (current > 0) menu.button(45, Gui.previous(), c -> audit(staff, text, current - 1));
            menu.button(48, Gui.icon(Material.HOPPER, "<yellow>Filter: <white>" + (text == null ? "all" : text), "Click for the next filter", "Or use /csm audit <text>"),
                    c -> audit(staff, AUDIT_FILTERS.get((index + 1) % AUDIT_FILTERS.size()), 0));
            menu.button(49, Gui.back(), c -> plugin.staffMenu.open(staff, 0));
            if (current + 1 < pages) menu.button(53, Gui.next(), c -> audit(staff, text, current + 1));
            plugin.gui.show(staff, menu);
        }, () -> Text.send(plugin, staff, "db-error"));
    }

    // ---- appeals ----

    private record Appeal(String id, String name, String text, long at) {}

    public void appeals(Player staff, int page) {
        if (!staff.hasPermission("cheatsmp.admin.appeals")) { Text.send(plugin, staff, "no-permission"); return; }
        plugin.db.then(plugin.db.call(c -> Database.query(c, "SELECT id, name, text, at FROM appeals WHERE status = 'open' ORDER BY at ASC LIMIT 200",
                r -> new Appeal(r.getString(1), r.getString(2), r.getString(3), r.getLong(4)))), list -> {
            if (!staff.isOnline()) return;
            Gui.Page menu = plugin.gui.page("Appeals", 6);
            int pages = Math.max(1, (list.size() + PER_PAGE - 1) / PER_PAGE), current = Math.max(0, Math.min(page, pages - 1));
            menu.set(4, Gui.icon(Material.BELL, "<gold><bold>Appeals", list.size() + " waiting", "Oldest first"));
            if (list.isEmpty()) menu.set(22, Gui.icon(Material.LIME_DYE, "<green>Nothing to review"));
            for (int i = 0; i < PER_PAGE && current * PER_PAGE + i < list.size(); i++) {
                Appeal a = list.get(current * PER_PAGE + i);
                List<String> lore = new ArrayList<>();
                lore.add("<dark_gray>" + ago(a.at()));
                lore.add("");
                lore.addAll(wrap(a.text()));
                lore.add("");
                lore.add("<green>▸ Left-click: approve and unmute");
                lore.add("<red>Right-click: deny");
                lore.add("<gray>Shift-click: view their notes");
                menu.button(slot(i), Gui.icon(Material.PAPER, "<yellow>#" + a.id() + " <white>" + safe(a.name()), lore.toArray(String[]::new)), c -> {
                    if (c.isShiftClick()) { plugin.staffMenu.player(staff, a.name()); return; }
                    plugin.appeals.resolve(staff, a.id(), !c.isRightClick());
                    Bukkit.getScheduler().runTaskLater(plugin, () -> appeals(staff, current), 10L);
                });
            }
            if (current > 0) menu.button(45, Gui.previous(), c -> appeals(staff, current - 1));
            menu.button(49, Gui.back(), c -> plugin.staffMenu.open(staff, 0));
            if (current + 1 < pages) menu.button(53, Gui.next(), c -> appeals(staff, current + 1));
            plugin.gui.show(staff, menu);
        }, () -> Text.send(plugin, staff, "db-error"));
    }

    // ---- accounts that share an address ----

    public void alts(Player staff, UUID uuid, String name) {
        if (!staff.hasPermission("cheatsmp.admin.alts")) { Text.send(plugin, staff, "no-permission"); return; }
        plugin.ipLog.alts(uuid, list -> {
            if (!staff.isOnline()) return;
            Gui.Page menu = plugin.gui.page("Alts: " + name, 6);
            menu.set(4, Gui.icon(Material.COMPASS, "<gold><bold>" + safe(name), "Accounts that logged in from the same address", "Compared as one-way hashes"));
            if (list.isEmpty()) menu.set(22, Gui.icon(Material.LIME_DYE, "<green>No linked accounts"));
            for (int i = 0; i < list.size(); i++) {
                var alt = list.get(i);
                var head = new org.bukkit.inventory.ItemStack(Material.PLAYER_HEAD);
                var meta = (org.bukkit.inventory.meta.SkullMeta) head.getItemMeta();
                meta.setOwningPlayer(Bukkit.getOfflinePlayer(alt.uuid()));
                head.setItemMeta(meta);
                menu.button(slot(i), Gui.style(head, "<yellow>" + safe(alt.name()), List.of("Last seen " + ago(alt.lastSeen()), "", "<yellow>▸ Click to open the staff page")),
                        c -> plugin.staffMenu.player(staff, alt.name()));
            }
            menu.button(49, Gui.back(), c -> plugin.staffMenu.player(staff, name));
            plugin.gui.show(staff, menu);
        }, () -> Text.send(plugin, staff, "db-error"));
    }

    // ---- punishment templates ----

    public void templates(Player staff, String name) {
        if (!staff.hasPermission("cheatsmp.admin.staffgui")) return;
        Gui.Page menu = plugin.gui.page("Punish: " + name, 4);
        var section = plugin.cfg("features").getConfigurationSection("moderation.templates");
        int index = 0;
        if (section != null) for (String id : section.getKeys(false)) {
            if (index >= 14) break;
            String command = section.getString(id + ".command", "").replace("{player}", name);
            if (command.isEmpty()) continue;
            Material icon = Material.matchMaterial(section.getString(id + ".icon", "PAPER"));
            menu.button(slot(index++), Gui.icon(icon == null ? Material.PAPER : icon, "<red>" + section.getString(id + ".name", id), "Runs <white>" + safe(CommandNames.display(command)), "<yellow>▸ Click, then confirm"),
                    c -> plugin.hub.confirm(staff, CommandNames.display(command), () -> {
                        staff.closeInventory();
                        staff.performCommand("cheatsmpcore:" + command);
                    }, () -> templates(staff, name)));
        }
        if (index == 0) menu.set(13, Gui.icon(Material.BARRIER, "<gray>No templates set up", "Add them under moderation.templates in features.yml"));
        menu.button(31, Gui.back(), c -> plugin.staffMenu.player(staff, name));
        plugin.gui.show(staff, menu);
    }
}
