package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/** Changes happen on the main thread; raid tracking reads membership from the database thread. */
public final class TeamModule implements Listener {
    private static final class Team {
        UUID owner;
        boolean friendlyFire;
        String home = "";
    }

    private final CheatSMPPlugin plugin;
    private final Map<String, Team> teams = new HashMap<>();
    private final Map<UUID, String> members = new ConcurrentHashMap<>();
    private final Map<UUID, Set<String>> invites = new HashMap<>();

    public TeamModule(CheatSMPPlugin plugin) throws Exception {
        this.plugin = plugin;
        plugin.db.call(c -> Database.query(c, "SELECT name, owner, ff, home FROM teams", r -> new String[]{r.getString(1), r.getString(2), r.getString(3), r.getString(4)}))
                .get(10, TimeUnit.SECONDS).forEach(row -> {
                    Team t = new Team();
                    t.owner = UUID.fromString(row[1]);
                    t.friendlyFire = row[2].equals("1");
                    t.home = row[3];
                    teams.put(row[0], t);
                });
        plugin.db.call(c -> Database.query(c, "SELECT uuid, team FROM team_members", r -> new String[]{r.getString(1), r.getString(2)}))
                .get(10, TimeUnit.SECONDS).forEach(row -> members.put(UUID.fromString(row[0]), row[1]));
    }

    public boolean isOwner(UUID id) {
        String name = members.get(id);
        return name != null && teams.get(name).owner.equals(id);
    }

    public List<String> invites(UUID id) {
        return List.copyOf(invites.getOrDefault(id, Set.of()));
    }

    public List<String> memberNames(String team) {
        return members.entrySet().stream().filter(e -> e.getValue().equals(team))
                .map(e -> Bukkit.getOfflinePlayer(e.getKey()).getName()).filter(Objects::nonNull).sorted().toList();
    }

    public String of(UUID id) {
        return members.get(id);
    }

    public boolean same(UUID a, UUID b) {
        if (!plugin.enabled("teams")) return false;
        String team = members.get(a);
        return team != null && team.equals(members.get(b));
    }

    private void save(String name, Team t) {
        plugin.db.update("REPLACE INTO teams (name,owner,ff,home) VALUES (?,?,?,?)", name, t.owner.toString(), t.friendlyFire ? 1 : 0, t.home);
    }

    private void join(UUID id, String name) {
        members.put(id, name);
        plugin.db.update("REPLACE INTO team_members (uuid,team) VALUES (?,?)", id.toString(), name);
    }

    private void leave(UUID id) {
        if (plugin.teamBank != null) plugin.teamBank.forget(id);
        members.remove(id);
        plugin.db.update("DELETE FROM team_members WHERE uuid = ?", id.toString());
    }

    private long size(String name) {
        return members.values().stream().filter(name::equals).count();
    }

    public void command(Player p, String[] a) {
        String sub = a.length == 0 ? "info" : a[0].toLowerCase(Locale.ROOT), arg = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "";
        UUID id = p.getUniqueId();
        String name = members.get(id);
        Team team = name == null ? null : teams.get(name);
        boolean owner = team != null && team.owner.equals(id);
        switch (sub) {
            case "create" -> {
                if (team != null || !arg.matches("[a-z0-9_]{3,16}") || teams.containsKey(arg)) { Text.send(plugin, p, "busy"); return; }
                Team t = new Team();
                t.owner = id;
                teams.put(arg, t);
                save(arg, t);
                join(id, arg);
            }
            case "invite" -> {
                Player other = Bukkit.getPlayerExact(arg);
                if (!owner || other == null || !p.canSee(other) || members.containsKey(other.getUniqueId())) { Text.send(plugin, p, "busy"); return; }
                invites.computeIfAbsent(other.getUniqueId(), k -> new HashSet<>()).add(name);
                Text.send(plugin, other, "team-invite", "player", p.getName(), "team", name);
            }
            case "join" -> {
                if (team != null || !teams.containsKey(arg) || !invites.getOrDefault(id, Set.of()).contains(arg)
                        || size(arg) >= plugin.cfg("more").getInt("teams.max-size")) { Text.send(plugin, p, "busy"); return; }
                invites.remove(id);
                join(id, arg);
            }
            case "leave" -> {
                if (team == null || owner) { Text.send(plugin, p, "busy"); return; }
                plugin.teamPerks.closeViewers(p);
                leave(id);
            }
            case "kick" -> {
                UUID target = !owner ? null : members.entrySet().stream().filter(e -> e.getValue().equals(name))
                        .map(Map.Entry::getKey).filter(u -> !u.equals(id) && arg.equalsIgnoreCase(Bukkit.getOfflinePlayer(u).getName())).findFirst().orElse(null);
                if (target == null) { Text.send(plugin, p, "busy"); return; }
                plugin.teamPerks.closeViewers(Bukkit.getPlayer(target));
                leave(target);
            }
            case "bank" -> {
                if (team == null) Text.send(plugin, p, "busy"); else plugin.teamBank.command(p, a);
                return;
            }
            case "disband" -> {
                if (!owner || !plugin.teamPerks.remove(name)) { Text.send(plugin, p, "busy"); return; }
                plugin.teamBank.onDisband(name, team.owner);
                List.copyOf(members.entrySet()).stream().filter(e -> e.getValue().equals(name)).forEach(e -> leave(e.getKey()));
                teams.remove(name);
                invites.values().forEach(s -> s.remove(name));
                plugin.db.update("DELETE FROM teams WHERE name = ?", name);
            }
            case "vault" -> {
                if (team == null) Text.send(plugin, p, "busy"); else plugin.teamPerks.open(p, name);
                return;
            }
            case "level" -> {
                if (team == null) Text.send(plugin, p, "busy"); else plugin.teamPerks.show(p, name);
                return;
            }
            case "top" -> {
                plugin.teamPerks.top(p);
                return;
            }
            case "ff" -> {
                if (!owner) { Text.send(plugin, p, "busy"); return; }
                team.friendlyFire = !team.friendlyFire;
                save(name, team);
            }
            case "sethome" -> {
                if (!owner) { Text.send(plugin, p, "busy"); return; }
                Location l = p.getLocation();
                team.home = l.getWorld().getName() + ";" + l.getX() + ";" + l.getY() + ";" + l.getZ();
                save(name, team);
            }
            case "home" -> {
                String[] s = team == null ? new String[0] : team.home.split(";");
                var world = s.length == 4 ? Bukkit.getWorld(s[0]) : null;
                if (world == null) { Text.send(plugin, p, "busy"); return; }
                Location to = new Location(world, Double.parseDouble(s[1]), Double.parseDouble(s[2]), Double.parseDouble(s[3]));
                plugin.travel.teleport(p, () -> to);
                return;
            }
            case "info" -> {
                if (team == null) { Text.send(plugin, p, "usage", "text", "/cteam create|invite|join|leave|kick|disband|sethome|home|ff|vault|bank|level|top, /ctc <message>"); return; }
                Text.send(plugin, p, "team-info", "name", name, "owner", Bukkit.getOfflinePlayer(team.owner).getName(), "ff", team.friendlyFire ? "on" : "off",
                        "members", String.join(", ", members.entrySet().stream().filter(e -> e.getValue().equals(name))
                                .map(e -> String.valueOf(Bukkit.getOfflinePlayer(e.getKey()).getName())).toList()));
                return;
            }
            default -> { Text.send(plugin, p, "busy"); return; }
        }
        Text.send(plugin, p, "done");
    }

    public void chat(Player p, String message) {
        String name = members.get(p.getUniqueId());
        if (name == null || message.isBlank()) { Text.send(plugin, p, "busy"); return; }
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (name.equals(members.get(other.getUniqueId()))) Text.send(plugin, other, "team-chat", "player", p.getName(), "text", message);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim) || !(e.getDamageSource().getCausingEntity() instanceof Player attacker)
                || attacker.equals(victim) || plugin.duels.inDuel(victim) || !same(victim.getUniqueId(), attacker.getUniqueId())) return;
        if (!teams.get(members.get(victim.getUniqueId())).friendlyFire) e.setCancelled(true);
    }
}
