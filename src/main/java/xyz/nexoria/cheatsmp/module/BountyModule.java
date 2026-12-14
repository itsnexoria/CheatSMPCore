package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.data.PlayerData;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;
import java.util.concurrent.TimeUnit;

/** Cache is main-thread only and mirrors the database. */
public final class BountyModule {
    public static final class Bounty {
        public final UUID target;
        public final String name;
        final Map<UUID, Double> contributions = new HashMap<>();

        Bounty(UUID target, String name) {
            this.target = target;
            this.name = name;
        }

        public double total() {
            return contributions.values().stream().mapToDouble(Double::doubleValue).sum();
        }
    }

    private final CheatSMPPlugin plugin;
    private final Map<UUID, Bounty> active = new HashMap<>();
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Set<UUID> pending = new HashSet<>();

    public BountyModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() throws Exception {
        plugin.db.call(c -> Database.query(c, "SELECT target, contributor, target_name, amount FROM bounties",
                        r -> new String[]{r.getString(1), r.getString(2), r.getString(3), r.getString(4)}))
                .get(10, TimeUnit.SECONDS)
                .forEach(r -> add(UUID.fromString(r[0]), r[2], UUID.fromString(r[1]), Double.parseDouble(r[3])));
    }

    private void add(UUID target, String name, UUID contributor, double amount) {
        active.computeIfAbsent(target, t -> new Bounty(t, name)).contributions.merge(contributor, amount, Double::sum);
    }

    public double total(UUID target) {
        Bounty b = active.get(target);
        return b == null ? 0 : b.total();
    }

    public List<Bounty> sorted() {
        return active.values().stream().sorted(Comparator.comparingDouble(Bounty::total).reversed()).toList();
    }

    public void place(Player from, Player target, double amount) {
        var cfg = plugin.cfg("bounties");
        double min = cfg.getDouble("minimum"), max = cfg.getDouble("maximum");
        if (!plugin.hooks.hasEconomy()) { Text.send(plugin, from, "no-economy"); return; }
        if (from.equals(target)) { Text.send(plugin, from, "bounty-self"); return; }
        // !(>=) also rejects NaN
        if (!(amount >= min && amount <= max)) { Text.send(plugin, from, "bounty-range", "min", min, "max", max); return; }
        UUID id = from.getUniqueId();
        long now = System.currentTimeMillis();
        if (pending.contains(id) || now < cooldowns.getOrDefault(id, 0L)) { Text.send(plugin, from, "bounty-cooldown"); return; }
        double value = Math.floor(amount * 100) / 100;
        double tax = plugin.enabled("sinks") ? Math.max(0, Math.min(100, plugin.cfg("extras").getDouble("sinks.bounty-tax-percent"))) / 100 : 0;
        double bounty = Math.floor(value * (1 - tax) * 100) / 100;
        if (!plugin.hooks.withdraw(from, value)) { Text.send(plugin, from, "bounty-funds"); return; }
        pending.add(id);
        cooldowns.put(id, now + cfg.getLong("cooldown-seconds") * 1000L);

        UUID targetId = target.getUniqueId();
        String targetName = target.getName(), fromName = from.getName();
        plugin.db.then(plugin.db.call(c -> {
            int changed = Database.exec(c, "UPDATE bounties SET amount = amount + ? WHERE target = ? AND contributor = ?",
                    bounty, targetId.toString(), id.toString());
            if (changed == 0) Database.exec(c, "INSERT INTO bounties (target,contributor,target_name,amount) VALUES (?,?,?,?)",
                    targetId.toString(), id.toString(), targetName, bounty);
            return true;
        }), ok -> {
            pending.remove(id);
            add(targetId, targetName, id, bounty);
            Text.broadcast(plugin, "bounty-set", "player", fromName, "amount", bounty, "target", targetName);
        }, () -> {
            pending.remove(id);
            plugin.hooks.deposit(from, value);
            Text.send(plugin, from, "db-error");
        });
    }

    /** Pays only after the rows are deleted, so a bounty can never be paid twice. */
    public void claim(Player killer, UUID victim) {
        if (!plugin.hooks.hasEconomy()) return;
        Bounty bounty = active.remove(victim);
        if (bounty == null) return;
        String killerName = killer.getName();
        PlayerData data = plugin.data.get(killer.getUniqueId());
        if (data != null) data.bountiesClaimed++;
        plugin.db.then(plugin.db.update("DELETE FROM bounties WHERE target = ?", bounty.target.toString()), rows -> {
            plugin.hooks.deposit(killer, bounty.total());
            if (killer.isOnline()) {
                Text.title(plugin, killer, "title-bounty");
                Text.sound(plugin, killer, "bounty");
            }
            plugin.audit("bounty-claim " + killerName + " " + bounty.name + " " + bounty.total());
            Text.broadcast(plugin, "bounty-claimed", "killer", killerName, "amount", bounty.total(), "target", bounty.name);
        }, () -> restore(bounty));
    }

    /** Admin removal with refunds. */
    public void remove(String targetName, CommandSender admin) {
        Bounty bounty = active.values().stream().filter(b -> b.name.equalsIgnoreCase(targetName)).findFirst().orElse(null);
        if (bounty == null) { Text.send(plugin, admin, "bounty-none"); return; }
        if (!plugin.hooks.hasEconomy()) { Text.send(plugin, admin, "no-economy"); return; }
        active.remove(bounty.target);
        plugin.db.then(plugin.db.update("DELETE FROM bounties WHERE target = ?", bounty.target.toString()), rows -> {
            bounty.contributions.forEach((uuid, amount) -> {
                OfflinePlayer contributor = Bukkit.getOfflinePlayer(uuid);
                plugin.hooks.deposit(contributor, amount);
            });
            Text.send(plugin, admin, "bounty-removed");
        }, () -> { restore(bounty); Text.send(plugin, admin, "db-error"); });
    }

    private void restore(Bounty bounty) {
        bounty.contributions.forEach((uuid, amount) -> add(bounty.target, bounty.name, uuid, amount));
    }
}
