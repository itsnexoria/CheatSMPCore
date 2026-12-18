package xyz.nexoria.cheatsmp.data;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;

import java.io.File;
import java.sql.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.logging.Level;

/** All SQL runs on one thread, so writes are ordered. Callbacks run on the main thread. */
public final class Database {
    public interface Work<T> { T run(Connection c) throws SQLException; }
    public interface Row<T> { T map(ResultSet r) throws SQLException; }

    private final CheatSMPPlugin plugin;
    private final ExecutorService thread = Executors.newSingleThreadExecutor(r -> new Thread(r, "CheatSMP-DB"));
    private final Queue<Runnable> callbacks = new ConcurrentLinkedQueue<>();
    private final boolean mysql;
    private Connection connection;

    public Database(CheatSMPPlugin plugin) throws Exception {
        this.plugin = plugin;
        this.mysql = "mysql".equalsIgnoreCase(plugin.cfg("database").getString("type"));
        call(c -> { createSchema(c); return null; }).get(30, TimeUnit.SECONDS);
    }

    private Connection connection() throws SQLException {
        if (connection != null && !connection.isClosed() && (!mysql || connection.isValid(2))) return connection;
        YamlConfiguration cfg = plugin.cfg("database");
        if (mysql) {
            String url = "jdbc:mysql://" + cfg.getString("mysql.host") + ":" + cfg.getInt("mysql.port") + "/"
                    + cfg.getString("mysql.database") + "?useSSL=" + cfg.getBoolean("mysql.use-ssl") + "&allowPublicKeyRetrieval=true";
            connection = DriverManager.getConnection(url, cfg.getString("mysql.username"), cfg.getString("mysql.password"));
        } else {
            connection = DriverManager.getConnection("jdbc:sqlite:" + new File(plugin.getDataFolder(), cfg.getString("sqlite-file", "data.db")));
            try (Statement s = connection.createStatement()) {
                s.execute("PRAGMA journal_mode=WAL");
                s.execute("PRAGMA synchronous=NORMAL");
                s.execute("PRAGMA busy_timeout=5000");
            }
        }
        return connection;
    }

    private void createSchema(Connection c) throws SQLException {
        String id = mysql ? "BIGINT AUTO_INCREMENT PRIMARY KEY" : "INTEGER PRIMARY KEY AUTOINCREMENT";
        String[] tables = {
            "players (uuid VARCHAR(36) PRIMARY KEY, name VARCHAR(16) NOT NULL, kills INT NOT NULL, deaths INT NOT NULL, streak INT NOT NULL, "
                + "best_streak INT NOT NULL, blocks_mined BIGINT NOT NULL, playtime BIGINT NOT NULL, money DOUBLE NOT NULL, raids INT NOT NULL, "
                + "bounties_claimed INT NOT NULL, survival_best BIGINT NOT NULL)",
            "bounties (target VARCHAR(36) NOT NULL, contributor VARCHAR(36) NOT NULL, target_name VARCHAR(16) NOT NULL, amount DOUBLE NOT NULL, PRIMARY KEY (target, contributor))",
            "kill_log (killer VARCHAR(36) NOT NULL, victim VARCHAR(36) NOT NULL, at BIGINT NOT NULL, PRIMARY KEY (killer, victim))",
            "placed (world VARCHAR(64) NOT NULL, x INT NOT NULL, y INT NOT NULL, z INT NOT NULL, owner VARCHAR(36) NOT NULL, PRIMARY KEY (world, x, y, z))",
            "escrow (id VARCHAR(36) PRIMARY KEY, uuid VARCHAR(36) NOT NULL, amount DOUBLE NOT NULL)",
            "allies (a VARCHAR(36) NOT NULL, b VARCHAR(36) NOT NULL, PRIMARY KEY (a, b))",
            "season_history (season INT NOT NULL, type VARCHAR(16) NOT NULL, place INT NOT NULL, name VARCHAR(16) NOT NULL)",
            "teams (name VARCHAR(16) PRIMARY KEY, owner VARCHAR(36) NOT NULL, ff INT NOT NULL, home VARCHAR(255) NOT NULL)",
            "team_members (uuid VARCHAR(36) PRIMARY KEY, team VARCHAR(16) NOT NULL)",
            "reports (id VARCHAR(8) PRIMARY KEY, at BIGINT NOT NULL, reporter VARCHAR(16) NOT NULL, target VARCHAR(16) NOT NULL, reason VARCHAR(200) NOT NULL)",
            "deaths (id VARCHAR(36) PRIMARY KEY, uuid VARCHAR(36) NOT NULL, at BIGINT NOT NULL, items " + (mysql ? "MEDIUMTEXT" : "TEXT") + " NOT NULL, restored INT NOT NULL)",
            "orders (id VARCHAR(8) PRIMARY KEY, owner VARCHAR(36) NOT NULL, owner_name VARCHAR(16) NOT NULL, material VARCHAR(64) NOT NULL, remaining INT NOT NULL, price DOUBLE NOT NULL, delivered INT NOT NULL)",
            "team_data (name VARCHAR(16) PRIMARY KEY, xp BIGINT NOT NULL, vault " + (mysql ? "MEDIUMTEXT" : "TEXT") + " NOT NULL)",
            "recruits (recruit VARCHAR(36) PRIMARY KEY, recruiter VARCHAR(36) NOT NULL, paid INT NOT NULL)",
            "punishments (id VARCHAR(36) PRIMARY KEY, uuid VARCHAR(36) NOT NULL, name VARCHAR(16) NOT NULL, type VARCHAR(8) NOT NULL, reason VARCHAR(200) NOT NULL, staff VARCHAR(16) NOT NULL, created BIGINT NOT NULL, expires BIGINT NOT NULL, active INT NOT NULL)",
            "ph_values (uuid VARCHAR(36) NOT NULL, id VARCHAR(32) NOT NULL, name VARCHAR(16) NOT NULL, value DOUBLE NOT NULL, PRIMARY KEY (uuid, id))",
            "tx_log (id " + id + ", uuid VARCHAR(36) NOT NULL, name VARCHAR(16) NOT NULL, at BIGINT NOT NULL, type VARCHAR(16) NOT NULL, amount DOUBLE NOT NULL, "
                + "item VARCHAR(64) NOT NULL, qty INT NOT NULL)",
            "mod_notes (id " + id + ", uuid VARCHAR(36) NOT NULL, name VARCHAR(16) NOT NULL, staff VARCHAR(16) NOT NULL, at BIGINT NOT NULL, note VARCHAR(300) NOT NULL)",
            "contracts (id VARCHAR(8) PRIMARY KEY, poster VARCHAR(36) NOT NULL, poster_name VARCHAR(16) NOT NULL, kind VARCHAR(8) NOT NULL, subject VARCHAR(40) NOT NULL, "
                + "subject_id VARCHAR(36) NOT NULL, amount INT NOT NULL, reward DOUBLE NOT NULL, expires BIGINT NOT NULL, hunter VARCHAR(36) NOT NULL, hunter_name VARCHAR(16) NOT NULL, progress INT NOT NULL)",
            "community (span VARCHAR(8) NOT NULL, stamp VARCHAR(12) NOT NULL, id VARCHAR(32) NOT NULL, progress BIGINT NOT NULL, done INT NOT NULL, PRIMARY KEY (span, stamp, id))",
            "community_contrib (span VARCHAR(8) NOT NULL, stamp VARCHAR(12) NOT NULL, id VARCHAR(32) NOT NULL, uuid VARCHAR(36) NOT NULL, name VARCHAR(16) NOT NULL, amount BIGINT NOT NULL, "
                + "eligible INT NOT NULL, claimed INT NOT NULL, money DOUBLE NOT NULL, commands VARCHAR(500) NOT NULL, PRIMARY KEY (span, stamp, id, uuid))",
            "tournament_log (at BIGINT NOT NULL, title VARCHAR(40) NOT NULL, champion VARCHAR(16) NOT NULL, runner_up VARCHAR(16) NOT NULL, players INT NOT NULL, pool DOUBLE NOT NULL)",
            "team_bank (team VARCHAR(16) PRIMARY KEY, balance DOUBLE NOT NULL)",
            "team_bank_perm (team VARCHAR(16) NOT NULL, uuid VARCHAR(36) NOT NULL, PRIMARY KEY (team, uuid))",
            "team_bank_log (id " + id + ", team VARCHAR(16) NOT NULL, at BIGINT NOT NULL, uuid VARCHAR(36) NOT NULL, name VARCHAR(16) NOT NULL, kind VARCHAR(10) NOT NULL, amount DOUBLE NOT NULL, balance DOUBLE NOT NULL)",
            "ip_log (uuid VARCHAR(36) NOT NULL, hash VARCHAR(32) NOT NULL, name VARCHAR(16) NOT NULL, last_seen BIGINT NOT NULL, PRIMARY KEY (uuid, hash))",
            "appeals (id " + id + ", uuid VARCHAR(36) NOT NULL, name VARCHAR(16) NOT NULL, at BIGINT NOT NULL, text VARCHAR(300) NOT NULL, "
                + "status VARCHAR(10) NOT NULL DEFAULT 'open', handler VARCHAR(16) NOT NULL DEFAULT '', outcome VARCHAR(200) NOT NULL DEFAULT '', notified INT NOT NULL DEFAULT 1)",
            "schema_log (name VARCHAR(64) PRIMARY KEY, at BIGINT NOT NULL)",
            "online_log (at BIGINT NOT NULL, online INT NOT NULL)",
            "raid_log (id " + id + ", at BIGINT NOT NULL, actor VARCHAR(36) NOT NULL, actor_name VARCHAR(16) NOT NULL, owner VARCHAR(36) NOT NULL, "
                + "action VARCHAR(16) NOT NULL, world VARCHAR(64) NOT NULL, x INT NOT NULL, y INT NOT NULL, z INT NOT NULL, material VARCHAR(64) NOT NULL)"
        };
        try (Statement s = c.createStatement()) {
            for (String table : tables) s.execute("CREATE TABLE IF NOT EXISTS " + table);
        }
        migrateCommunityPeriodColumn(c, "community");
        migrateCommunityPeriodColumn(c, "community_contrib");
        for (String column : new String[]{"assists INT NOT NULL DEFAULT 0", "elo INT NOT NULL DEFAULT 1000"}) {
            try (Statement s = c.createStatement()) { s.execute("ALTER TABLE players ADD COLUMN " + column); logStep(c, "players." + column.split(" ")[0]); }
            catch (SQLException exists) { plugin.debug("Column: " + exists.getMessage()); }
        }
        for (String column : new String[]{"status VARCHAR(10) NOT NULL DEFAULT 'open'", "handler VARCHAR(16) NOT NULL DEFAULT ''",
                "handled BIGINT NOT NULL DEFAULT 0", "outcome VARCHAR(200) NOT NULL DEFAULT ''", "notified INT NOT NULL DEFAULT 1"}) {
            try (Statement s = c.createStatement()) { s.execute("ALTER TABLE reports ADD COLUMN " + column); logStep(c, "reports." + column.split(" ")[0]); }
            catch (SQLException exists) { plugin.debug("Column: " + exists.getMessage()); }
        }
        for (String index : new String[]{"tx_log_player ON tx_log (uuid, at)", "tx_log_at ON tx_log (at)", "mod_notes_player ON mod_notes (uuid, at)", "ip_log_hash ON ip_log (hash)", "team_bank_log_team ON team_bank_log (team, at)", "team_bank_perm_uuid ON team_bank_perm (uuid)", "contracts_hunter ON contracts (hunter)", "community_contrib_uuid ON community_contrib (uuid, claimed)", "appeals_player ON appeals (uuid, status)", "online_log_at ON online_log (at)", "raid_log_actor ON raid_log (actor, at)", "raid_log_owner ON raid_log (owner, at)",
                "punishments_player ON punishments (uuid, type, active)", "deaths_player ON deaths (uuid, at)", "raid_log_pos ON raid_log (world, x, z)", "raid_log_at ON raid_log (at)"}) {
            try (Statement s = c.createStatement()) { s.execute("CREATE INDEX " + index); }
            catch (SQLException exists) { plugin.debug("Index: " + exists.getMessage()); }
        }
        long cutoff = System.currentTimeMillis() - plugin.cfg("reputation").getLong("raids.log-retention-days", 30) * 86_400_000L;
        exec(c, "DELETE FROM raid_log WHERE at < ?", cutoff);
        exec(c, "DELETE FROM reports WHERE status = 'closed' AND handled < ?", System.currentTimeMillis() - 30L * 86_400_000L);
    }

    /** Older databases used `period`; current queries and schema use `span`. */
    private void migrateCommunityPeriodColumn(Connection c, String table) throws SQLException {
        boolean hasPeriod = false;
        boolean hasSpan = false;
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT * FROM " + table + " WHERE 1 = 0")) {
            ResultSetMetaData columns = rs.getMetaData();
            for (int i = 1; i <= columns.getColumnCount(); i++) {
                String name = columns.getColumnName(i);
                hasPeriod |= "period".equalsIgnoreCase(name);
                hasSpan |= "span".equalsIgnoreCase(name);
            }
        }
        if (hasPeriod && !hasSpan) {
            try (Statement s = c.createStatement()) {
                s.execute("ALTER TABLE " + table + " RENAME COLUMN period TO span");
            }
            logStep(c, table + ".period_to_span");
            plugin.getLogger().info("Migrated " + table + ".period to .span");
        }
    }

    public <T> CompletableFuture<T> call(Work<T> work) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return work.run(connection());
            } catch (SQLException e) {
                plugin.getLogger().log(Level.SEVERE, "Database error", e);
                throw new CompletionException(e);
            }
        }, thread);
    }

    /** Remembers that a schema upgrade ran, for /csm metrics. */
    private void logStep(Connection c, String name) throws SQLException {
        exec(c, "INSERT INTO schema_log (name, at) VALUES (?, ?)", name, System.currentTimeMillis());
    }

    public CompletableFuture<Integer> update(String sql, Object... args) {
        return call(c -> exec(c, sql, args));
    }

    /** success/failure are invoked on the main thread, including during shutdown. */
    public <T> void then(CompletableFuture<T> future, Consumer<T> success, Runnable failure) {
        future.whenComplete((value, error) -> {
            callbacks.add(() -> { if (error == null) success.accept(value); else failure.run(); });
            if (plugin.isEnabled()) {
                try { Bukkit.getScheduler().runTask(plugin, this::drain); }
                catch (IllegalStateException | IllegalArgumentException ignored) { /* close() drains */ }
            }
        });
    }

    private void drain() {
        Runnable next;
        while ((next = callbacks.poll()) != null) {
            try { next.run(); }
            catch (RuntimeException e) { plugin.getLogger().log(Level.SEVERE, "Callback failed", e); }
        }
    }

    public static int exec(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement s = prepare(c, sql, args)) {
            return s.executeUpdate();
        }
    }

    public static <T> List<T> query(Connection c, String sql, Row<T> row, Object... args) throws SQLException {
        try (PreparedStatement s = prepare(c, sql, args); ResultSet r = s.executeQuery()) {
            List<T> out = new ArrayList<>();
            while (r.next()) out.add(row.map(r));
            return out;
        }
    }

    private static PreparedStatement prepare(Connection c, String sql, Object... args) throws SQLException {
        PreparedStatement s = c.prepareStatement(sql);
        for (int i = 0; i < args.length; i++) s.setObject(i + 1, args[i]);
        return s;
    }

    /** SQLite snapshot into backups/, keeping the newest N. */
    public CompletableFuture<String> backup() {
        int keep = Math.max(1, plugin.cfg("config").getInt("backup-keep", 10));
        return call(c -> {
            if (mysql) return "skipped (MySQL)";
            File dir = new File(plugin.getDataFolder(), "backups");
            dir.mkdirs();
            File file = new File(dir, "data-" + System.currentTimeMillis() + ".db");
            exec(c, "VACUUM INTO ?", file.getAbsolutePath());
            File[] old = dir.listFiles((d, n) -> n.startsWith("data-") && n.endsWith(".db"));
            if (old != null) {
                Arrays.sort(old, Comparator.comparing(File::getName).reversed());
                for (int i = keep; i < old.length; i++) old[i].delete();
            }
            return file.getName();
        });
    }

    public void close() {
        thread.shutdown();
        try {
            if (!thread.awaitTermination(30, TimeUnit.SECONDS)) plugin.getLogger().severe("Database queue did not finish in time");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        drain();
        try { if (connection != null) connection.close(); }
        catch (SQLException e) { plugin.getLogger().log(Level.WARNING, "Close failed", e); }
    }
}
