package xyz.nexoria.cheatsmp.command;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/** /csm zone, koth, boss, event, untag, alts, backup */
final class WorldCommands {
    // subcommand=permission suffix
    static final Map<String, String> NODES = Arrays.stream(("zone=zones koth=events boss=events event=events untag=combat alts=alts "
            + "backup=backup config=config holo=holograms season=seasons duel=zones reports=reports rollback=rollback kit=kits tx=tx econreport=tx audit=audit metrics=metrics setup=info").split(" "))
            .map(pair -> pair.split("=")).collect(Collectors.toMap(p -> p[0], p -> p[1]));
    private final CheatSMPPlugin plugin;

    WorldCommands(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    void run(CommandSender s, String[] a) {
        String sub = a[0].toLowerCase(Locale.ROOT), arg = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        var loc = plugin.cfg("locations");
        switch (sub) {
            case "zone" -> {
                if (arg.equals("list")) {
                    plugin.zones.all().forEach(z -> s.sendMessage(Component.text(z.name() + " " + (z.safe() ? "safe " : "pvp ")
                            + z.world() + " " + z.x() + "," + z.z() + " r" + z.radius())));
                    return;
                }
                if (arg.equals("remove") && a.length == 3 && a[2].matches("[A-Za-z0-9_-]+")) {
                    loc.set("zones." + a[2], null);
                } else if (arg.equals("set") && a.length == 5 && s instanceof Player p && a[2].matches("[A-Za-z0-9_-]+")
                        && (a[3].equals("safe") || a[3].equals("pvp")) && number(a[4]) > 0) {
                    Location l = p.getLocation();
                    String base = "zones." + a[2] + ".";
                    loc.set(base + "world", l.getWorld().getName());
                    loc.set(base + "x", l.getBlockX());
                    loc.set(base + "z", l.getBlockZ());
                    loc.set(base + "radius", number(a[4]));
                    loc.set(base + "type", a[3]);
                } else { usage(s); return; }
                saved(s);
                plugin.zones.load();
            }
            case "tx" -> {
                if (!(s instanceof Player p) || a.length < 2) { s.sendMessage(Component.text("/csm tx <player>")); return; }
                plugin.data.find(a[1], d -> {
                    if (d == null) { Text.send(plugin, s, "unknown-player"); return; }
                    plugin.ledgerMenu.open(p, d.uuid, d.name, 0, 0, p::closeInventory);
                });
            }
            case "econreport" -> {
                int hours = 24;
                if (a.length > 1) {
                    try { hours = Math.max(1, Math.min(720, Integer.parseInt(a[1]))); }
                    catch (NumberFormatException ignored) { s.sendMessage(Component.text("/csm econreport [hours]")); return; }
                }
                plugin.ledger.report(s, hours);
            }
            case "reports" -> plugin.staff.reports(s, a);
            case "rollback" -> plugin.staff.rollback(s, a);
            case "kit" -> {
                String kit = a.length == 3 ? a[2].toLowerCase(Locale.ROOT) : "";
                if (!(s instanceof Player p) || !kit.matches("[a-z0-9_]{1,16}") || !(arg.equals("save") || arg.equals("delete"))) {
                    s.sendMessage(Component.text("/csm kit save|delete <name>"));
                    return;
                }
                if (arg.equals("save") && plugin.duels.inDuel(p)) { Text.send(plugin, s, "busy"); return; }
                plugin.cfg("kits").set("kits." + kit, null);
                if (arg.equals("save")) {
                    plugin.cfg("kits").set("kits." + kit + ".data", java.util.Base64.getEncoder()
                            .encodeToString(org.bukkit.inventory.ItemStack.serializeItemsAsBytes(p.getInventory().getContents())));
                }
                plugin.saveConfigFile("kits");
                plugin.audit(s.getName() + " kit " + arg + " " + kit);
                Text.send(plugin, s, "done");
            }
            case "config" -> {
                if (s instanceof Player p) plugin.configMenu.open(p);
            }
            case "holo" -> {
                var board = a.length == 3 ? xyz.nexoria.cheatsmp.module.Board.parse(a[2]) : null;
                if (board == null || !(s instanceof Player p) || !(arg.equals("create") || arg.equals("remove"))) { usage(s); return; }
                if (arg.equals("create")) plugin.holograms.create(board, p.getLocation()); else plugin.holograms.delete(board);
                Text.send(plugin, s, "done");
            }
            case "season" -> {
                if (!arg.equals("end") || a.length != 3 || !a[2].equals("confirm")) { s.sendMessage(Component.text("/csm season end confirm")); return; }
                plugin.audit(s.getName() + " ended the season");
                plugin.seasons.end();
            }
            case "duel" -> {
                if (!(s instanceof Player p) || !(arg.equals("a") || arg.equals("b"))) { usage(s); return; }
                Location l = p.getLocation();
                loc.set("duel." + arg + ".world", l.getWorld().getName());
                loc.set("duel." + arg + ".x", l.getX());
                loc.set("duel." + arg + ".y", l.getY());
                loc.set("duel." + arg + ".z", l.getZ());
                saved(s);
            }
            case "koth", "boss" -> {
                if (s instanceof Player p && sub.equals("koth") && arg.equals("end")) {
                    Location l = p.getLocation();
                    loc.set("koth.end.world", l.getWorld().getName());
                    loc.set("koth.end.x", l.getX());
                    loc.set("koth.end.y", l.getY());
                    loc.set("koth.end.z", l.getZ());
                    saved(s);
                    return;
                }
                if (!(s instanceof Player p) || !arg.equals("set") || (sub.equals("koth") && (a.length != 3 || number(a[2]) <= 0))) {
                    usage(s);
                    return;
                }
                Location l = p.getLocation();
                loc.set(sub + ".world", l.getWorld().getName());
                loc.set(sub + ".x", l.getX());
                loc.set(sub + ".y", l.getY());
                loc.set(sub + ".z", l.getZ());
                if (sub.equals("koth")) loc.set("koth.radius", number(a[2]));
                saved(s);
            }
            case "event" -> {
                if (a.length == 1) { plugin.events.status(s); return; }
                if (a.length != 3 || !(arg.equals("start") || arg.equals("stop"))) { usage(s); return; }
                String why = plugin.events.set(a[2].toLowerCase(Locale.ROOT), arg.equals("start"));
                if (why == null) {
                    Text.send(plugin, s, "done");
                    plugin.audit(s.getName() + " event " + arg + " " + a[2]);
                } else {
                    s.sendMessage(Component.text("Could not " + arg + " " + a[2] + ": " + why + "."));
                }
            }
            case "untag" -> {
                Player target = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : null;
                if (target == null) { Text.send(plugin, s, "unknown-player"); return; }
                plugin.combat.clear(target);
                Text.send(plugin, s, "done");
                plugin.audit(s.getName() + " untagged " + target.getName());
            }
            case "alts" -> {
                if (a.length < 2) { s.sendMessage(Component.text("/csm alts <player>")); return; }
                plugin.data.find(a[1], d -> {
                    if (d == null) { Text.send(plugin, s, "unknown-player"); return; }
                    if (s instanceof Player staff && plugin.enabled("gui")) { plugin.staffTools.alts(staff, d.uuid, d.name); return; }
                    plugin.ipLog.alts(d.uuid, list -> s.sendMessage(Component.text("Accounts sharing an address with " + d.name + ": "
                            + (list.isEmpty() ? "none" : list.stream().map(xyz.nexoria.cheatsmp.module.IpLog.Alt::name).collect(Collectors.joining(", "))))),
                            () -> Text.send(plugin, s, "db-error"));
                });
            }
            case "audit" -> {
                String filter = a.length > 1 ? String.join(" ", java.util.Arrays.copyOfRange(a, 1, a.length)) : null;
                if (s instanceof Player staff && plugin.enabled("gui")) { plugin.staffTools.audit(staff, filter, 0); return; }
                plugin.db.then(plugin.db.call(c -> {
                    try {
                        return xyz.nexoria.cheatsmp.util.AuditTail.read(plugin.getDataFolder().toPath().resolve("audit.log"), 10, filter);
                    } catch (java.io.IOException e) {
                        return List.<String>of();
                    }
                }), lines -> lines.forEach(line -> s.sendMessage(Component.text(line))), () -> Text.send(plugin, s, "db-error"));
            }
            case "metrics" -> plugin.metrics.report(s);
            case "setup" -> plugin.setup.send(s);
            case "backup" -> plugin.db.then(plugin.db.backup(), name -> s.sendMessage(Component.text("Backup: " + name)),
                    () -> Text.send(plugin, s, "db-error"));
            default -> usage(s);
        }
    }

    private void usage(CommandSender s) {
        Text.send(plugin, s, "admin-usage");
    }

    private void saved(CommandSender s) {
        plugin.saveLocations();
        plugin.audit(s.getName() + " changed locations.yml");
        Text.send(plugin, s, "done");
    }

    private static int number(String text) {
        try { return Math.min(10_000, Integer.parseInt(text)); }
        catch (NumberFormatException e) { return -1; }
    }

    static List<String> names() {
        return List.of("zone", "koth", "boss", "event", "untag", "alts", "backup", "config", "holo", "season", "duel", "reports", "rollback", "kit", "tx", "econreport", "audit", "metrics", "setup");
    }
}
