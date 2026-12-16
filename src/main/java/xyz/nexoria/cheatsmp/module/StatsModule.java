package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.data.PlayerData;
import xyz.nexoria.cheatsmp.util.Text;

import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.TimeUnit;

public final class StatsModule implements Listener {
    public record Entry(String name, double value, UUID uuid) {}

    private final CheatSMPPlugin plugin;
    private final AntiFarm antiFarm = new AntiFarm();
    private final AntiFarm assistFarm = new AntiFarm();
    private final Map<Board, List<Entry>> boards = new EnumMap<>(Board.class);

    public StatsModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void loadRecentKills() throws Exception {
        long cutoff = System.currentTimeMillis() - window();
        plugin.db.call(c -> Database.query(c, "SELECT killer, victim, at FROM kill_log WHERE at > ?",
                        r -> new String[]{r.getString(1), r.getString(2), r.getString(3)}, cutoff))
                .get(10, TimeUnit.SECONDS)
                .forEach(k -> antiFarm.restore(UUID.fromString(k[0]), UUID.fromString(k[1]), Long.parseLong(k[2])));
    }

    private long window() {
        return plugin.cfg("bounties").getLong("repeat-kill-cooldown-seconds") * 1000L;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getPlayer();
        Player killer = victim.getKiller();
        if (killer == null) killer = plugin.combat.lastAttacker(victim);
        Map<UUID, Double> damagers = plugin.combat.damagers(victim);
        if (killer != null && "top-damage".equals(plugin.cfg("extras").getString("assists.kill-credit"))) {
            Player top = damagers.entrySet().stream().sorted(Map.Entry.<UUID, Double>comparingByValue().reversed())
                    .map(x -> Bukkit.getPlayer(x.getKey())).filter(Objects::nonNull).findFirst().orElse(null);
            if (top != null) killer = top;
        }
        plugin.combat.clear(victim);

        PlayerData v = plugin.data.get(victim.getUniqueId());
        if (v == null) return;
        plugin.data.snapshot(victim, v);
        v.deaths++;
        v.streak = 0;
        plugin.data.save(v);

        if (killer != null) {
            // recap for the victim and a trophy head from the killer
            Text.send(plugin, victim, "usage", "text", "Killed by " + killer.getName() + " (" + String.format(Locale.US, "%.1f", killer.getHealth())
                    + " hp left) with " + killer.getInventory().getItemInMainHand().getType().name().toLowerCase(Locale.ROOT)
                    + ". Damage: " + damagers.entrySet().stream().map(x -> Bukkit.getOfflinePlayer(x.getKey()).getName() + " "
                    + String.format(Locale.US, "%.1f", x.getValue())).collect(java.util.stream.Collectors.joining(", ")));
        }
        if (killer == null || killer.equals(victim)) return;
        e.deathMessage(Text.msg(plugin, "kill", "killer", killer.getName(), "victim", victim.getName()));
        if (!creditKill(killer, victim.getUniqueId(), victim.getName(), victim.getAddress(), victim.getLocation())) return;
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        if (head.getItemMeta() instanceof SkullMeta meta) {
            meta.setOwningPlayer(victim);
            head.setItemMeta(meta);
        }
        e.getDrops().add(head);
        assist(victim, killer, damagers);
    }

    private void assist(Player victim, Player killer, Map<UUID, Double> damagers) {
        if (!plugin.enabled("assists")) return;
        var cfg = plugin.cfg("extras");
        double total = damagers.values().stream().mapToDouble(Double::doubleValue).sum();
        damagers.forEach((id, amount) -> {
            Player p = Bukkit.getPlayer(id);
            if (p == null || p.equals(killer) || amount < total * cfg.getDouble("assists.min-damage-percent") / 100 || sameIp(p, victim.getAddress())) return;
            PlayerData d = plugin.data.get(id);
            if (d == null || !assistFarm.tryCount(id, victim.getUniqueId(), System.currentTimeMillis(), window())) return;
            d.assists++;
            double money = cfg.getDouble("assists.money");
            if (money > 0 && plugin.hooks.hasEconomy()) plugin.hooks.deposit(p, money);
            Text.send(plugin, p, "assist", "victim", victim.getName());
            plugin.data.save(d);
        });
    }

    /** Returns false for farmed kills. Also used for combat-log bodies (address unknown). */
    public boolean creditKill(Player killer, UUID victim, String victimName, InetSocketAddress address, Location where) {
        PlayerData k = plugin.data.get(killer.getUniqueId());
        if (k == null) return false;
        long now = System.currentTimeMillis();
        if (sameIp(killer, address) || !antiFarm.tryCount(killer.getUniqueId(), victim, now, window())) {
            Text.send(plugin, killer, "kill-farmed");
            for (Player staff : Bukkit.getOnlinePlayers()) {
                if (staff.hasPermission("cheatsmp.admin.alerts")) Text.send(plugin, staff, "farm-alert", "killer", killer.getName(), "victim", victimName);
            }
            plugin.audit("farm-kill " + killer.getName() + " -> " + victimName);
            return false;
        }
        plugin.db.update("REPLACE INTO kill_log (killer,victim,at) VALUES (?,?,?)",
                killer.getUniqueId().toString(), victim.toString(), now);
        if (plugin.enabled("stats")) k.kills++;
        if (plugin.enabled("killstreaks")) {
            k.streak++;
            k.bestStreak = Math.max(k.bestStreak, k.streak);
            rewardStreak(killer, k.streak);
        }
        if (plugin.enabled("bounties")) plugin.bounties.claim(killer, victim);
        plugin.quests.progress(killer, "KILL", 1);
        plugin.contracts.onKill(killer, victim, victimName);
        plugin.events.killed(killer);
        double bonus = plugin.cfg("zones").getDouble("pvp-kill-money");
        if (bonus > 0 && plugin.zones.isPvp(where) && plugin.hooks.hasEconomy()) {
            plugin.hooks.deposit(killer, bonus);
            Text.send(plugin, killer, "zone-reward", "amount", bonus);
        }
        plugin.data.save(k);
        return true;
    }

    private boolean sameIp(Player a, InetSocketAddress y) {
        if (!plugin.cfg("bounties").getBoolean("block-same-ip")) return false;
        InetSocketAddress x = a.getAddress();
        return x != null && y != null && x.getAddress().equals(y.getAddress());
    }

    private void rewardStreak(Player killer, int streak) {
        var cfg = plugin.cfg("killstreaks");
        int from = cfg.getInt("broadcast-from"), every = Math.max(1, cfg.getInt("broadcast-every"));
        if (streak >= from && (streak - from) % every == 0) {
            Text.broadcast(plugin, "streak", "player", killer.getName(), "streak", streak);
            Text.title(plugin, killer, "title-streak", "streak", streak);
            Text.sound(plugin, killer, "streak");
        }
        var milestone = cfg.getConfigurationSection("milestones." + streak);
        if (milestone == null) return;
        double money = milestone.getDouble("money");
        if (money > 0 && plugin.hooks.hasEconomy()) plugin.hooks.deposit(killer, money);
        for (String command : milestone.getStringList("commands")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("{player}", killer.getName()));
        }
        Text.send(plugin, killer, "streak-reward", "streak", streak);
    }

    public void refreshLeaderboards() {
        int size = plugin.cfg("config").getInt("leaderboard-size", 10);
        for (Board board : Board.values()) {
            // expression comes from the enum, never from user input
            String sql = "SELECT name, " + board.sql(plugin) + " AS v, uuid FROM players ORDER BY v DESC LIMIT ?";
            plugin.db.then(plugin.db.call(c -> Database.query(c, sql, r -> new Entry(r.getString(1), r.getDouble(2), UUID.fromString(r.getString(3))), size)),
                    list -> boards.put(board, list), () -> {});
        }
    }

    public List<Entry> top(Board board) {
        return boards.getOrDefault(board, List.of());
    }
}
