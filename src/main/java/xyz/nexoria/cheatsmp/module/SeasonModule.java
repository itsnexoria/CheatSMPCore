package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.data.PlayerData;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

public final class SeasonModule {
    private record Winner(int season, String type, int rank, String name, UUID uuid) {}
    private final CheatSMPPlugin plugin;
    private boolean ending;
    private int current;

    public SeasonModule(CheatSMPPlugin plugin) throws Exception {
        this.plugin = plugin;
        current = plugin.db.call(c -> Database.query(c, "SELECT COALESCE(MAX(season), 0) + 1 FROM season_history", r -> r.getInt(1)).get(0))
                .get(10, java.util.concurrent.TimeUnit.SECONDS);
    }

    public int current() {
        return current;
    }

    /** Archives winners and resets stats in one transaction, then pays. Money and playtime are kept. */
    public void end() {
        if (ending) return;
        ending = true;
        plugin.data.saveAll();
        List<Board> boards = plugin.cfg("extras").getStringList("season.boards").stream().map(Board::parse).filter(Objects::nonNull).toList();
        List<Double> rewards = plugin.cfg("extras").getDoubleList("season.rewards");
        List<String> expressions = boards.stream().map(b -> b.sql(plugin)).toList();
        plugin.db.then(plugin.db.call(c -> {
            c.setAutoCommit(false);
            try {
                int season = Database.query(c, "SELECT COALESCE(MAX(season), 0) + 1 FROM season_history", r -> r.getInt(1)).get(0);
                List<Winner> winners = new ArrayList<>();
                for (int i = 0; i < boards.size(); i++) {
                    String type = boards.get(i).id();
                    int[] rank = {0};
                    winners.addAll(Database.query(c, "SELECT name, uuid FROM players WHERE " + expressions.get(i) + " > 0 ORDER BY " + expressions.get(i) + " DESC LIMIT 3",
                            r -> new Winner(season, type, ++rank[0], r.getString(1), UUID.fromString(r.getString(2)))));
                }
                for (Winner w : winners) {
                    Database.exec(c, "INSERT INTO season_history (season,type,place,name) VALUES (?,?,?,?)", w.season, w.type, w.rank, w.name);
                }
                // marker row so an empty season still advances the number
                Database.exec(c, "INSERT INTO season_history (season,type,place,name) VALUES (?,?,?,?)", season, "end", 0, "-");
                Database.exec(c, "UPDATE players SET kills=0, deaths=0, streak=0, best_streak=0, blocks_mined=0, raids=0, bounties_claimed=0, assists=0, elo=1000");
                c.commit();
                return winners;
            } catch (java.sql.SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }), winners -> {
            ending = false;
            current++;
            for (var p : Bukkit.getOnlinePlayers()) {
                PlayerData d = plugin.data.get(p.getUniqueId());
                if (d == null) continue;
                d.kills = d.deaths = d.streak = d.bestStreak = d.raids = d.bountiesClaimed = d.assists = 0;
                d.blocksMined = 0;
                d.elo = 1000;
                plugin.data.save(d);
            }
            for (Winner w : winners) {
                if (w.rank <= rewards.size() && plugin.hooks.hasEconomy()) plugin.hooks.deposit(Bukkit.getOfflinePlayer(w.uuid), rewards.get(w.rank - 1));
            }
            Text.announce(plugin, "season-ended");
            plugin.stats.refreshLeaderboards();
        }, () -> ending = false);
    }

    public void show(CommandSender to) {
        plugin.db.then(plugin.db.call(c -> Database.query(c, "SELECT season, type, place, name FROM season_history ORDER BY season DESC, type, place LIMIT 16",
                r -> new Winner(r.getInt(1), r.getString(2), r.getInt(3), r.getString(4), null))), rows -> {
            int last = rows.isEmpty() ? 0 : rows.get(0).season;
            Text.send(plugin, to, "season-info", "number", last + 1);
            rows.stream().filter(w -> w.season == last && w.rank > 0).forEach(w ->
                    to.sendMessage(Text.msg(plugin, "season-winner", "number", w.season, "type", w.type, "rank", w.rank, "player", w.name)));
        }, () -> Text.send(plugin, to, "db-error"));
    }
}
