package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.gui.Gui;
import xyz.nexoria.cheatsmp.util.Text;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.temporal.IsoFields;
import java.util.*;

/**
 * Daily and weekly goals the whole server works on together. Progress comes from the same events as
 * quests (QuestModule.progress), so every quest type works here too.
 */
public final class Challenges implements Listener {
    private static final String[] PERIODS = {"daily", "weekly"};
    private static final String SEPARATOR = " ;; ";

    private static final class Contribution {
        UUID uuid;
        String name;
        long amount;
        boolean eligible, claimed, dirty;
        double money;
        String commands = "";
    }

    private static final class Active {
        String period, stamp, id, type, name;
        long goal, min, progress;
        boolean done, loaded, dirty;
        final Map<UUID, Contribution> contributions = new HashMap<>();
    }

    private final CheatSMPPlugin plugin;
    private final Map<String, Active> active = new LinkedHashMap<>();

    public Challenges(CheatSMPPlugin plugin) {
        this.plugin = plugin;
        refresh();
    }

    // ---- which challenges are running ----

    private static String stamp(String period) {
        LocalDate today = LocalDate.now();
        return period.equals("daily") ? today.toString()
                : today.get(IsoFields.WEEK_BASED_YEAR) + "-W" + today.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
    }

    private static long resetAt(String period) {
        ZonedDateTime now = ZonedDateTime.now();
        int days = period.equals("daily") ? 1 : 8 - now.getDayOfWeek().getValue();
        return now.toLocalDate().plusDays(days).atStartOfDay(now.getZone()).toInstant().toEpochMilli();
    }

    private ConfigurationSection pool(String period) {
        return plugin.cfg("challenges").getConfigurationSection(period + ".pool");
    }

    /** The same ids for everyone: shuffled with the date as the seed. */
    private List<String> pick(String period, String stamp) {
        ConfigurationSection pool = pool(period);
        if (pool == null) return List.of();
        List<String> ids = new ArrayList<>(pool.getKeys(false));
        Collections.sort(ids);
        Collections.shuffle(ids, new Random((period + stamp).hashCode()));
        return ids.subList(0, Math.max(0, Math.min(ids.size(), plugin.cfg("challenges").getInt(period + ".slots", 2))));
    }

    /** Starts today's and this week's challenges and drops the ones that ended. */
    public void refresh() {
        for (String period : PERIODS) {
            String stamp = stamp(period);
            flush();
            active.values().removeIf(a -> a.period.equals(period) && !a.stamp.equals(stamp));
            for (String id : pick(period, stamp)) {
                String key = period + "/" + id;
                ConfigurationSection c = pool(period).getConfigurationSection(id);
                if (active.containsKey(key) || c == null) continue;
                Active a = new Active();
                a.period = period;
                a.stamp = stamp;
                a.id = id;
                a.type = c.getString("type", "KILL");
                a.name = c.getString("name", id);
                a.goal = Math.max(1, c.getLong("goal", 100));
                a.min = Math.max(1, c.getLong("min", 1));
                active.put(key, a);
                load(a);
            }
        }
    }

    private void load(Active a) {
        plugin.db.then(plugin.db.call(c -> {
            long[] row = Database.query(c, "SELECT progress, done FROM community WHERE period = ? AND stamp = ? AND id = ?",
                    r -> new long[]{r.getLong(1), r.getLong(2)}, a.period, a.stamp, a.id).stream().findFirst().orElse(new long[]{0, 0});
            List<Contribution> rows = Database.query(c, "SELECT uuid, name, amount, eligible, claimed, money, commands FROM community_contrib WHERE period = ? AND stamp = ? AND id = ?", r -> {
                Contribution x = new Contribution();
                x.uuid = UUID.fromString(r.getString(1));
                x.name = r.getString(2);
                x.amount = r.getLong(3);
                x.eligible = r.getInt(4) == 1;
                x.claimed = r.getInt(5) == 1;
                x.money = r.getDouble(6);
                x.commands = r.getString(7);
                return x;
            }, a.period, a.stamp, a.id);
            return Map.entry(row, rows);
        }), loaded -> {
            if (active.get(a.period + "/" + a.id) != a) return;
            // anything counted while this was loading is added on top of what was saved
            if (a.progress > 0) a.dirty = true;
            a.progress += loaded.getKey()[0];
            a.done = a.done || loaded.getKey()[1] == 1;
            for (Contribution saved : loaded.getValue()) {
                Contribution now = a.contributions.get(saved.uuid);
                if (now == null) a.contributions.put(saved.uuid, saved);
                else { now.amount += saved.amount; now.name = saved.name; now.dirty = true; }
            }
            a.loaded = true;
        }, () -> plugin.getLogger().warning("Could not load challenge " + a.id));
    }

    // ---- progress ----

    public void progress(Player p, String type, int amount) {
        if (!plugin.enabled("challenges") || amount <= 0) return;
        GameMode mode = p.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) return;
        for (Active a : List.copyOf(active.values())) {
            if (a.done || !a.type.equalsIgnoreCase(type)) continue;
            a.progress += amount;
            a.dirty = true;
            Contribution c = a.contributions.computeIfAbsent(p.getUniqueId(), k -> {
                Contribution x = new Contribution();
                x.uuid = k;
                return x;
            });
            c.name = p.getName();
            c.amount += amount;
            c.dirty = true;
            if (a.progress >= a.goal) complete(a);
        }
    }

    private void complete(Active a) {
        a.done = true;
        a.dirty = true;
        ConfigurationSection cfg = pool(a.period) == null ? null : pool(a.period).getConfigurationSection(a.id);
        double base = cfg == null ? 0 : cfg.getDouble("money");
        List<Double> top = cfg == null ? List.of() : cfg.getDoubleList("top");
        String commands = cfg == null ? "" : String.join(SEPARATOR, cfg.getStringList("commands"));
        List<Contribution> eligible = a.contributions.values().stream().filter(c -> c.amount >= a.min)
                .sorted(Comparator.comparingLong((Contribution c) -> -c.amount)).toList();
        for (int rank = 0; rank < eligible.size(); rank++) {
            Contribution c = eligible.get(rank);
            c.eligible = true;
            c.money = base + (rank < top.size() ? top.get(rank) : 0);
            c.commands = commands;
            c.dirty = true;
            Player online = Bukkit.getPlayer(c.uuid);
            if (online != null) {
                c.claimed = true;
                give(online, a.name, c.money, c.commands);
            }
        }
        Text.broadcast(plugin, "challenge-done", "name", a.name, "players", eligible.size());
        plugin.audit("challenge " + a.period + "/" + a.id + " completed, " + eligible.size() + " qualified");
        flush();
    }

    private void give(Player p, String name, double money, String commands) {
        if (money > 0 && plugin.hooks.hasEconomy()) plugin.hooks.deposit(p, money);
        for (String command : commands.split(SEPARATOR)) {
            if (!command.isBlank()) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("{player}", p.getName()));
        }
        Text.send(plugin, p, "challenge-reward", "name", name, "money", money);
    }

    // ---- saving ----

    public void flush() {
        for (Active a : active.values()) {
            if (!a.loaded || !a.dirty && a.contributions.values().stream().noneMatch(c -> c.dirty)) continue;
            a.dirty = false;
            plugin.db.update("REPLACE INTO community (period, stamp, id, progress, done) VALUES (?,?,?,?,?)", a.period, a.stamp, a.id, a.progress, a.done ? 1 : 0);
            for (Contribution c : a.contributions.values()) {
                if (!c.dirty) continue;
                c.dirty = false;
                plugin.db.update("REPLACE INTO community_contrib (period, stamp, id, uuid, name, amount, eligible, claimed, money, commands) VALUES (?,?,?,?,?,?,?,?,?,?)",
                        a.period, a.stamp, a.id, c.uuid.toString(), c.name == null ? "?" : c.name, c.amount, c.eligible ? 1 : 0, c.claimed ? 1 : 0, c.money, c.commands);
            }
        }
    }

    public void tickMinute() {
        if (!plugin.enabled("challenges")) return;
        refresh();
        flush();
    }

    // ---- rewards for people who were offline when a goal was met ----

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline()) claimPending(p); }, 120L);
    }

    private record Pending(String period, String stamp, String id, double money, String commands) {}

    private void claimPending(Player p) {
        if (!plugin.enabled("challenges")) return;
        plugin.db.then(plugin.db.call(c -> {
            List<Pending> rows = Database.query(c, "SELECT period, stamp, id, money, commands FROM community_contrib WHERE uuid = ? AND eligible = 1 AND claimed = 0",
                    r -> new Pending(r.getString(1), r.getString(2), r.getString(3), r.getDouble(4), r.getString(5)), p.getUniqueId().toString());
            List<Pending> won = new ArrayList<>();
            for (Pending row : rows) {
                // only one claim can win this update
                if (Database.exec(c, "UPDATE community_contrib SET claimed = 1 WHERE uuid = ? AND period = ? AND stamp = ? AND id = ? AND claimed = 0",
                        p.getUniqueId().toString(), row.period(), row.stamp(), row.id()) > 0) won.add(row);
            }
            return won;
        }), won -> {
            for (Pending row : won) {
                Active a = active.get(row.period() + "/" + row.id());
                if (a != null && a.stamp.equals(row.stamp())) {
                    Contribution c = a.contributions.get(p.getUniqueId());
                    if (c != null) c.claimed = true;
                }
                if (p.isOnline()) give(p, nameOf(row), row.money(), row.commands());
                else plugin.hooks.deposit(p, row.money());
            }
        }, () -> {});
    }

    private String nameOf(Pending row) {
        ConfigurationSection pool = pool(row.period());
        ConfigurationSection c = pool == null ? null : pool.getConfigurationSection(row.id());
        return c == null ? row.id() : c.getString("name", row.id());
    }

    // ---- the screen ----

    private static String timeLeft(String period) {
        long minutes = Math.max(0, (resetAt(period) - System.currentTimeMillis()) / 60_000);
        return minutes >= 1440 ? minutes / 1440 + "d " + minutes % 1440 / 60 + "h" : minutes / 60 + "h " + minutes % 60 + "m";
    }

    public void open(Player p) {
        if (!plugin.enabled("challenges")) { Text.send(plugin, p, "module-disabled"); return; }
        Gui.Page page = plugin.gui.page("Community challenges", 4);
        page.set(4, Gui.icon(Material.BEACON, "<gold><bold>Community challenges", "Everyone's progress counts together", "Help enough to share the reward"));
        int daily = 10, weekly = 19;
        for (Active a : active.values()) {
            int slot = a.period.equals("daily") ? daily++ : weekly++;
            if (slot > (a.period.equals("daily") ? 16 : 25)) continue;
            ConfigurationSection cfg = pool(a.period) == null ? null : pool(a.period).getConfigurationSection(a.id);
            Material icon = cfg == null ? null : Material.matchMaterial(cfg.getString("icon", "BEACON"));
            Contribution mine = a.contributions.get(p.getUniqueId());
            long yours = mine == null ? 0 : mine.amount;
            List<String> lore = new ArrayList<>();
            lore.add((a.period.equals("daily") ? "Daily" : "Weekly") + " challenge <dark_gray>- resets in " + timeLeft(a.period));
            lore.add("");
            lore.add(Gui.bar(Math.min(a.progress, a.goal), a.goal));
            lore.add("<white>" + Math.min(a.progress, a.goal) + " <gray>/ <white>" + a.goal + " <gray>" + a.type.toLowerCase(Locale.ROOT));
            lore.add("");
            if (a.done) {
                lore.add("<green>✔ Completed");
                lore.add(mine != null && mine.eligible ? (mine.claimed ? "<green>Your reward was paid" : "<yellow>Your reward arrives when you are online") : "<gray>You did not qualify");
            } else {
                lore.add("You added <white>" + yours + (yours >= a.min ? " <green>✔ qualified" : " <gray>(need " + a.min + " to share the reward)"));
                if (cfg != null) lore.add("Reward <green>$" + cfg.getDouble("money") + (cfg.getDoubleList("top").isEmpty() ? "" : " <gray>+ bonus for the top " + cfg.getDoubleList("top").size()));
            }
            List<Contribution> leaders = a.contributions.values().stream().sorted(Comparator.comparingLong((Contribution c) -> -c.amount)).limit(3).toList();
            if (!leaders.isEmpty()) {
                lore.add("");
                lore.add("<gold>Top contributors");
                for (int i = 0; i < leaders.size(); i++) lore.add("<gray>" + (i + 1) + ". <white>" + leaders.get(i).name + " <gray>" + leaders.get(i).amount);
            }
            page.set(slot, Gui.icon(a.done ? Material.LIME_DYE : icon == null ? Material.BEACON : icon, (a.done ? "<green>" : "<gold>") + a.name, lore.toArray(String[]::new)));
        }
        if (active.isEmpty()) page.set(13, Gui.icon(Material.BARRIER, "<gray>No challenges are set up"));
        page.button(31, Gui.back(), c -> plugin.hub.main(p));
        plugin.gui.show(p, page);
    }
}
