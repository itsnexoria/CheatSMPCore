package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.data.PlayerData;
import xyz.nexoria.cheatsmp.hook.Papi;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import java.util.function.Consumer;

/** Top ten plus one player's position, for built-in stats, bounties and configured placeholders. */
public final class Rankings {
    public record Row(String name, Material icon, List<String> top, String value, int rank) {}
    private record Extra(String id, String name, Material icon, String placeholder) {}

    private final CheatSMPPlugin plugin;

    public Rankings(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private List<Extra> extras() {
        var section = plugin.cfg("leaderboards").getConfigurationSection("placeholders");
        List<Extra> out = new ArrayList<>();
        if (section != null) for (String id : section.getKeys(false)) {
            String placeholder = section.getString(id + ".placeholder", "");
            Material icon = Material.matchMaterial(section.getString(id + ".icon", "PAPER"));
            if (!placeholder.isEmpty() && id.length() <= 32) {
                out.add(new Extra(id, section.getString(id + ".name", id), icon != null && icon.isItem() ? icon : Material.PAPER, placeholder));
            }
        }
        return out;
    }

    private static Double number(String text) {
        if (text == null) return null;
        try {
            double v = Double.parseDouble(text.replaceAll("[,$ ]", ""));
            return Double.isFinite(v) ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Stores this player's placeholder values so they can be ranked while offline. */
    public void snapshot(Player p) {
        String uuid = p.getUniqueId().toString(), name = p.getName();
        for (Extra extra : extras()) {
            Double value = number(Papi.resolve(p, extra.placeholder));
            if (value != null) plugin.db.update("REPLACE INTO ph_values (uuid,id,name,value) VALUES (?,?,?,?)", uuid, extra.id, name, value);
        }
    }

    public void snapshotAll() {
        if (plugin.enabled("stats")) Bukkit.getOnlinePlayers().forEach(this::snapshot);
    }

    public void load(UUID target, Consumer<List<Row>> callback) {
        Player online = Bukkit.getPlayer(target);
        PlayerData d = plugin.data.get(target);
        if (online != null && d != null) {
            // queued ahead of the query, so the numbers are current
            plugin.data.snapshot(online, d);
            plugin.data.save(d);
            snapshot(online);
        }
        List<Board> boards = Arrays.stream(Board.values()).filter(b -> !b.isReputation() || plugin.enabled("reputation")).toList();
        List<String> expressions = boards.stream().map(b -> b.sql(plugin)).toList();
        List<Extra> extras = extras();
        String uuid = target.toString();
        Row bounty = bounty(target);
        plugin.db.then(plugin.db.call(c -> {
            List<Row> rows = new ArrayList<>();
            for (int i = 0; i < boards.size(); i++) {
                Board board = boards.get(i);
                String x = expressions.get(i); // built from the enum and numeric config only
                rows.add(row(c, board.id(), board.icon, board::format,
                        "SELECT name, " + x + " AS v FROM players WHERE " + x + " > 0 ORDER BY v DESC LIMIT 10",
                        "SELECT " + x + " FROM players WHERE uuid = ?", new Object[]{uuid},
                        "SELECT COUNT(*) + 1 FROM players WHERE " + x + " > ?", new Object[0]));
            }
            for (Extra e : extras) {
                rows.add(row(c, e.name, e.icon, v -> String.format(Locale.US, v == Math.rint(v) ? "%,.0f" : "%,.2f", v),
                        "SELECT name, value AS v FROM ph_values WHERE id = '" + e.id.replace("'", "''") + "' AND value > 0 ORDER BY v DESC LIMIT 10",
                        "SELECT value FROM ph_values WHERE uuid = ? AND id = ?", new Object[]{uuid, e.id},
                        "SELECT COUNT(*) + 1 FROM ph_values WHERE value > ? AND id = ?", new Object[]{e.id}));
            }
            rows.add(bounty);
            return rows;
        }), callback, () -> callback.accept(List.of()));
    }

    private interface Format { String apply(double value); }

    private static Row row(Connection c, String name, Material icon, Format format, String topSql, String mineSql, Object[] mineArgs,
                           String rankSql, Object[] rankArgs) throws SQLException {
        int[] position = {0};
        List<String> top = Database.query(c, topSql, r -> "#" + ++position[0] + " <white>" + r.getString(1) + " <yellow>" + format.apply(r.getDouble(2)));
        double mine = Database.query(c, mineSql, r -> r.getDouble(1), mineArgs).stream().findFirst().orElse(0.0);
        int rank = 0;
        if (mine > 0) {
            List<Object> args = new ArrayList<>(List.of(mine));
            args.addAll(Arrays.asList(rankArgs));
            rank = Database.query(c, rankSql, r -> r.getInt(1), args.toArray()).get(0);
        }
        return new Row(name, icon, top, format.apply(mine), rank);
    }

    private Row bounty(UUID target) {
        var list = plugin.bounties.sorted();
        List<String> top = new ArrayList<>();
        int rank = 0;
        for (int i = 0; i < list.size(); i++) {
            if (i < 10) top.add("#" + (i + 1) + " <white>" + list.get(i).name + " <yellow>" + Board.MONEY.format(list.get(i).total()));
            if (list.get(i).target.equals(target)) rank = i + 1;
        }
        return new Row("bounty", Material.GOLD_INGOT, top, Board.MONEY.format(plugin.bounties.total(target)), rank);
    }

    /** Non-numeric placeholders cannot be ranked but are still worth showing on a profile. */
    public List<String[]> textValues(Player p) {
        List<String[]> out = new ArrayList<>();
        for (Extra e : extras()) {
            String value = Papi.resolve(p, e.placeholder);
            if (value != null && number(value) == null) out.add(new String[]{e.name, value});
        }
        return out;
    }
}
