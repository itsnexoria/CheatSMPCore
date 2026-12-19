package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.Amounts;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * A shared bank for each team. The owner decides who may take money out; every deposit and withdrawal
 * is written to a history. Rules live under team-bank in features.yml.
 */
public final class TeamBank {
    public record Entry(long at, String name, String kind, double amount, double balance) {}

    private final CheatSMPPlugin plugin;
    private final Map<String, Double> balances = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, Set<UUID>> allowed = new HashMap<>();
    private final Set<String> busy = new HashSet<>();
    private final Map<UUID, Long> lastWithdraw = new HashMap<>();

    public TeamBank(CheatSMPPlugin plugin) throws Exception {
        this.plugin = plugin;
        plugin.db.call(c -> Database.query(c, "SELECT team, balance FROM team_bank", r -> Map.entry(r.getString(1), r.getDouble(2))))
                .get(10, TimeUnit.SECONDS).forEach(e -> balances.put(e.getKey(), e.getValue()));
        plugin.db.call(c -> Database.query(c, "SELECT team, uuid FROM team_bank_perm", r -> new String[]{r.getString(1), r.getString(2)}))
                .get(10, TimeUnit.SECONDS).forEach(row -> allowed.computeIfAbsent(row[0], k -> new HashSet<>()).add(UUID.fromString(row[1])));
    }

    private String rule(String key, String fallback) {
        return plugin.cfg("features").getString("team-bank." + key, fallback).toLowerCase(Locale.ROOT);
    }

    public double balance(String team) {
        return balances.getOrDefault(team, 0.0);
    }

    public boolean canDeposit(UUID id) {
        String team = plugin.teams.of(id);
        return team != null && (!rule("deposit", "members").equals("owner") || plugin.teams.isOwner(id));
    }

    public boolean canWithdraw(UUID id) {
        String team = plugin.teams.of(id);
        if (team == null) return false;
        if (plugin.teams.isOwner(id)) return true;
        return switch (rule("withdraw", "allowed")) {
            case "members" -> true;
            case "allowed" -> allowed.getOrDefault(team, Set.of()).contains(id);
            default -> false;
        };
    }

    public boolean isAllowed(String team, UUID id) {
        return allowed.getOrDefault(team, Set.of()).contains(id);
    }

    public boolean usesAllowList() {
        return rule("withdraw", "allowed").equals("allowed");
    }

    // ---- commands ----

    /** /team bank [deposit <amount> | withdraw <amount> | allow <player> | history] */
    public void command(Player p, String[] a) {
        if (!plugin.enabled("teambank")) { Text.send(plugin, p, "module-disabled"); return; }
        String sub = a.length < 2 ? "" : a[1].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "deposit", "withdraw" -> {
                double amount = a.length > 2 ? Amounts.parse(a[2]) : Double.NaN;
                if (Double.isNaN(amount)) { Text.send(plugin, p, "usage", "text", "/cteam bank " + sub + " <amount, such as 5000 or 2.5k>"); return; }
                if (sub.equals("deposit")) deposit(p, amount); else withdraw(p, amount);
            }
            case "allow" -> {
                if (a.length < 3) { Text.send(plugin, p, "usage", "text", "/cteam bank allow <member>"); return; }
                toggleAllowed(p, a[2]);
            }
            case "history" -> {
                if (plugin.enabled("gui")) plugin.teamBankMenu.history(p, 0);
                else Text.send(plugin, p, "usage", "text", "/cteam bank");
            }
            default -> {
                String team = plugin.teams.of(p.getUniqueId());
                if (team == null) { Text.send(plugin, p, "busy"); return; }
                if (plugin.enabled("gui")) plugin.teamBankMenu.open(p);
                else Text.send(plugin, p, "bank-balance", "team", team, "balance", Math.round(balance(team)));
            }
        }
    }

    // ---- money ----

    public void deposit(Player p, double amount) {
        String team = plugin.teams.of(p.getUniqueId());
        var cfg = plugin.cfg("features");
        if (!plugin.enabled("teambank") || team == null) { Text.send(plugin, p, "busy"); return; }
        if (!canDeposit(p.getUniqueId())) { Text.send(plugin, p, "bank-denied-deposit"); return; }
        if (amount < cfg.getDouble("team-bank.min-deposit", 100)) { Text.send(plugin, p, "bank-too-small", "min", cfg.getDouble("team-bank.min-deposit", 100)); return; }
        if (balance(team) + amount > cfg.getDouble("team-bank.max-balance", 10_000_000)) { Text.send(plugin, p, "bank-too-big"); return; }
        if (!busy.add(team)) { Text.send(plugin, p, "busy"); return; }
        plugin.ledger.note("team bank", 1);
        if (!plugin.hooks.hasEconomy() || !plugin.hooks.withdraw(p, amount)) {
            busy.remove(team);
            Text.send(plugin, p, "too-poor");
            return;
        }
        long now = System.currentTimeMillis();
        plugin.db.then(plugin.db.call(c -> {
            if (Database.exec(c, "UPDATE team_bank SET balance = balance + ? WHERE team = ?", amount, team) == 0) {
                Database.exec(c, "INSERT INTO team_bank (team, balance) VALUES (?, ?)", team, amount);
            }
            double after = Database.query(c, "SELECT balance FROM team_bank WHERE team = ?", r -> r.getDouble(1), team).get(0);
            Database.exec(c, "INSERT INTO team_bank_log (team, at, uuid, name, kind, amount, balance) VALUES (?,?,?,?,?,?,?)",
                    team, now, p.getUniqueId().toString(), p.getName(), "deposit", amount, after);
            return after;
        }), after -> {
            busy.remove(team);
            balances.put(team, after);
            Text.send(plugin, p, "bank-deposited", "amount", amount, "team", team, "balance", Math.round(after));
        }, () -> {
            busy.remove(team);
            plugin.ledger.note("team bank", 1);
            plugin.hooks.deposit(p, amount);
            Text.send(plugin, p, "db-error");
        });
    }

    public void withdraw(Player p, double amount) {
        String team = plugin.teams.of(p.getUniqueId());
        var cfg = plugin.cfg("features");
        if (!plugin.enabled("teambank") || team == null) { Text.send(plugin, p, "busy"); return; }
        if (!canWithdraw(p.getUniqueId())) { Text.send(plugin, p, "bank-denied-withdraw"); return; }
        lastWithdraw.values().removeIf(at -> System.currentTimeMillis() - at > 3_600_000L);
        long wait = cfg.getLong("team-bank.withdraw-cooldown-seconds", 60) * 1000 - (System.currentTimeMillis() - lastWithdraw.getOrDefault(p.getUniqueId(), 0L));
        if (wait > 0 && !plugin.teams.isOwner(p.getUniqueId())) { Text.send(plugin, p, "bank-cooldown", "seconds", wait / 1000 + 1); return; }
        if (amount > balance(team)) { Text.send(plugin, p, "bank-insufficient"); return; }
        if (!busy.add(team)) { Text.send(plugin, p, "busy"); return; }
        long now = System.currentTimeMillis();
        plugin.db.then(plugin.db.call(c -> {
            // only one withdrawal can win when two happen at once
            if (Database.exec(c, "UPDATE team_bank SET balance = balance - ? WHERE team = ? AND balance >= ?", amount, team, amount) == 0) return -1.0;
            double after = Database.query(c, "SELECT balance FROM team_bank WHERE team = ?", r -> r.getDouble(1), team).get(0);
            Database.exec(c, "INSERT INTO team_bank_log (team, at, uuid, name, kind, amount, balance) VALUES (?,?,?,?,?,?,?)",
                    team, now, p.getUniqueId().toString(), p.getName(), "withdraw", amount, after);
            return after;
        }), after -> {
            busy.remove(team);
            if (after < 0) { Text.send(plugin, p, "bank-insufficient"); return; }
            balances.put(team, after);
            lastWithdraw.put(p.getUniqueId(), System.currentTimeMillis());
            plugin.ledger.note("team bank", 1);
            plugin.hooks.deposit(p, amount);
            plugin.audit(p.getName() + " withdrew $" + amount + " from team " + team);
            Text.send(plugin, p, "bank-withdrawn", "amount", amount, "team", team, "balance", Math.round(after));
        }, () -> {
            busy.remove(team);
            Text.send(plugin, p, "db-error");
        });
    }

    // ---- who may withdraw ----

    public void toggleAllowed(Player owner, String memberName) {
        String team = plugin.teams.of(owner.getUniqueId());
        if (team == null || !plugin.teams.isOwner(owner.getUniqueId())) { Text.send(plugin, owner, "busy"); return; }
        plugin.data.find(memberName, d -> {
            if (d == null || !team.equals(plugin.teams.of(d.uuid)) || d.uuid.equals(owner.getUniqueId())) { Text.send(plugin, owner, "busy"); return; }
            Set<UUID> set = allowed.computeIfAbsent(team, k -> new HashSet<>());
            if (set.remove(d.uuid)) {
                plugin.db.update("DELETE FROM team_bank_perm WHERE team = ? AND uuid = ?", team, d.uuid.toString());
                Text.send(plugin, owner, "bank-revoked", "player", d.name);
            } else {
                set.add(d.uuid);
                plugin.db.update("REPLACE INTO team_bank_perm (team, uuid) VALUES (?, ?)", team, d.uuid.toString());
                Text.send(plugin, owner, "bank-allowed", "player", d.name);
            }
        });
    }

    /** A member left or was kicked: they lose any withdrawal permission. */
    public void forget(UUID id) {
        allowed.values().forEach(set -> set.remove(id));
        plugin.db.update("DELETE FROM team_bank_perm WHERE uuid = ?", id.toString());
    }

    /** The team was deleted: whatever is left goes to the owner. */
    public void onDisband(String team, UUID owner) {
        double left = balances.getOrDefault(team, 0.0);
        balances.remove(team);
        allowed.remove(team);
        plugin.db.update("DELETE FROM team_bank WHERE team = ?", team);
        plugin.db.update("DELETE FROM team_bank_perm WHERE team = ?", team);
        if (left > 0 && plugin.hooks.hasEconomy()) {
            plugin.ledger.note("team bank", 1);
            plugin.hooks.deposit(Bukkit.getOfflinePlayer(owner), left);
            plugin.audit("team " + team + " disbanded, $" + left + " paid to its owner");
            Player online = Bukkit.getPlayer(owner);
            if (online != null) Text.send(plugin, online, "bank-withdrawn", "amount", left, "team", team, "balance", 0);
        }
    }

    // ---- history ----

    public void history(String team, Consumer<List<Entry>> done) {
        plugin.db.then(plugin.db.call(c -> Database.query(c, "SELECT at, name, kind, amount, balance FROM team_bank_log WHERE team = ? ORDER BY at DESC LIMIT 200",
                r -> new Entry(r.getLong(1), r.getString(2), r.getString(3), r.getDouble(4), r.getDouble(5)), team)), done, () -> done.accept(List.of()));
    }
}
