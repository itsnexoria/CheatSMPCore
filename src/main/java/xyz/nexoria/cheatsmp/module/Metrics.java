package xyz.nexoria.cheatsmp.module;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.Text;

import java.time.Instant;
import java.time.ZoneId;
import java.util.*;

/** /csm metrics: how busy the server is and which schema upgrades have run. */
public final class Metrics implements Listener {
    private final CheatSMPPlugin plugin;
    private int peak, samples;

    public Metrics(CheatSMPPlugin plugin) {
        this.plugin = plugin;
        plugin.db.update("DELETE FROM online_log WHERE at < ?", System.currentTimeMillis() - 30L * 86_400_000L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        peak = Math.max(peak, Bukkit.getOnlinePlayers().size());
    }

    /** Called once a minute; records the player count every five. */
    public void tickMinute() {
        if (++samples % 5 != 0) return;
        plugin.db.update("INSERT INTO online_log (at, online) VALUES (?,?)", System.currentTimeMillis(), Bukkit.getOnlinePlayers().size());
    }

    private record Summary(long players, long trades, double volume, long reports, long appeals, long bounties, double[] hourAverage, List<String> steps) {}

    public void report(CommandSender to) {
        long day = System.currentTimeMillis() - 86_400_000L, week = System.currentTimeMillis() - 7 * 86_400_000L;
        plugin.db.then(plugin.db.call(c -> {
            long players = Database.query(c, "SELECT COUNT(*) FROM players", r -> r.getLong(1)).get(0);
            long trades = Database.query(c, "SELECT COUNT(*) FROM tx_log WHERE at > ?", r -> r.getLong(1), day).get(0);
            double volume = Database.query(c, "SELECT COALESCE(SUM(ABS(amount)), 0) FROM tx_log WHERE at > ?", r -> r.getDouble(1), day).get(0);
            long reports = Database.query(c, "SELECT COUNT(*) FROM reports WHERE status <> 'closed'", r -> r.getLong(1)).get(0);
            long appeals = Database.query(c, "SELECT COUNT(*) FROM appeals WHERE status = 'open'", r -> r.getLong(1)).get(0);
            long bounties = Database.query(c, "SELECT COUNT(DISTINCT target) FROM bounties", r -> r.getLong(1)).get(0);
            double[] sum = new double[24];
            int[] count = new int[24];
            for (long[] row : Database.query(c, "SELECT at, online FROM online_log WHERE at > ?", r -> new long[]{r.getLong(1), r.getLong(2)}, week)) {
                int hour = Instant.ofEpochMilli(row[0]).atZone(ZoneId.systemDefault()).getHour();
                sum[hour] += row[1];
                count[hour]++;
            }
            double[] average = new double[24];
            for (int h = 0; h < 24; h++) average[h] = count[h] == 0 ? 0 : sum[h] / count[h];
            List<String> steps = Database.query(c, "SELECT name FROM schema_log ORDER BY at DESC LIMIT 5", r -> r.getString(1));
            return new Summary(players, trades, volume, reports, appeals, bounties, average, steps);
        }), s -> {
            to.sendMessage(Component.text("Players known: " + s.players() + ", online now " + Bukkit.getOnlinePlayers().size() + ", peak since restart " + peak));
            to.sendMessage(Component.text("Last 24h: " + s.trades() + " money changes, $" + Math.round(s.volume()) + " moved"));
            to.sendMessage(Component.text("Waiting: " + s.reports() + " report(s), " + s.appeals() + " appeal(s); " + s.bounties() + " player(s) with a bounty"));
            List<Integer> hours = new ArrayList<>();
            for (int h = 0; h < 24; h++) if (s.hourAverage()[h] > 0) hours.add(h);
            hours.sort((a, b) -> Double.compare(s.hourAverage()[b], s.hourAverage()[a]));
            if (hours.isEmpty()) to.sendMessage(Component.text("Busiest hours: no data yet (sampled every 5 minutes)"));
            else {
                StringBuilder out = new StringBuilder("Busiest hours (server time, 7 days): ");
                for (int i = 0; i < Math.min(3, hours.size()); i++) {
                    int h = hours.get(i);
                    out.append(i > 0 ? ", " : "").append(String.format("%02d:00", h)).append(" (").append(String.format(Locale.US, "%.1f", s.hourAverage()[h])).append(" online)");
                }
                to.sendMessage(Component.text(out.toString()));
            }
            to.sendMessage(Component.text("Recent upgrades: " + (s.steps().isEmpty() ? "none recorded" : String.join(", ", s.steps()))));
        }, () -> Text.send(plugin, to, "db-error"));
    }
}
