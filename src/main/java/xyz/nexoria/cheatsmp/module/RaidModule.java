package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.ExplosionResult;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.data.PlayerData;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

/** Ownership = who placed the block. Lookups and sessions live on the DB thread. */
public final class RaidModule implements Listener {
    public record Log(long at, String actor, String action, String world, int x, int y, int z, String material) {}
    private record Pos(String world, int x, int y, int z, String material) {
        static Pos of(Block b) {
            return new Pos(b.getWorld().getName(), b.getX(), b.getY(), b.getZ(), b.getType().name());
        }
    }
    private static final class Session {
        String owner, world;
        int x, z, score;
        long last;
        boolean counted;
        final Set<UUID> participants = new HashSet<>(), credited = new HashSet<>();
    }

    private static final String WHERE = " WHERE world = ? AND x = ? AND y = ? AND z = ?";
    private final CheatSMPPlugin plugin;
    private final List<Session> sessions = new ArrayList<>(); // DB thread only

    public RaidModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Pos p = Pos.of(e.getBlockPlaced());
        plugin.db.update("REPLACE INTO placed (world,x,y,z,owner) VALUES (?,?,?,?,?)",
                p.world, p.x, p.y, p.z, e.getPlayer().getUniqueId().toString());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        handle(e.getPlayer(), Pos.of(e.getBlock()), "BREAK", 1, true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        // wind charges only trigger blocks
        if (e.getExplosionResult() != ExplosionResult.DESTROY && e.getExplosionResult() != ExplosionResult.DESTROY_WITH_DECAY) return;
        Player source = e.getEntity() instanceof TNTPrimed tnt && tnt.getSource() instanceof Player p ? p : null;
        for (Block b : e.blockList()) {
            Pos pos = Pos.of(b);
            if (source != null) handle(source, pos, "EXPLODE", 1, false);
            else forget(pos);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().forEach(b -> forget(Pos.of(b)));
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        forget(Pos.of(e.getBlock()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onOpen(PlayerInteractEvent e) {
        if (!plugin.enabled("raids")) return;
        Block b = e.getClickedBlock();
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND || b == null
                || e.useInteractedBlock() == org.bukkit.event.Event.Result.DENY
                || (e.getPlayer().isSneaking() && e.getItem() != null)
                || !(b.getState(false) instanceof Container)) return;
        handle(e.getPlayer(), Pos.of(b), "OPEN", plugin.cfg("reputation").getInt("raids.container-score"), false);
    }

    private void forget(Pos p) {
        plugin.db.update("DELETE FROM placed" + WHERE, p.world, p.x, p.y, p.z);
    }

    private void handle(Player player, Pos p, String action, int score, boolean mined) {
        UUID actor = player.getUniqueId();
        String actorName = player.getName();
        plugin.db.then(plugin.db.call(c -> {
            List<String> owners = Database.query(c, "SELECT owner FROM placed" + WHERE, r -> r.getString(1), p.world, p.x, p.y, p.z);
            if (!action.equals("OPEN")) Database.exec(c, "DELETE FROM placed" + WHERE, p.world, p.x, p.y, p.z);
            Set<UUID> raiders = !plugin.enabled("raids") || owners.isEmpty() || owners.get(0).equals(actor.toString())
                    || plugin.allies.allied(actor, UUID.fromString(owners.get(0)))
                    ? Set.<UUID>of() : record(c, actor, actorName, owners.get(0), p, action, score);
            return Map.entry(owners.isEmpty(), raiders);
        }), result -> {
            // placed blocks never count as mined, which stops place/break farming
            PlayerData miner = plugin.data.get(actor);
            if (mined && result.getKey() && miner != null) {
                miner.blocksMined++;
                Player online = Bukkit.getPlayer(actor);
                if (online != null) plugin.quests.progress(online, "MINE", 1);
            }
            result.getValue().forEach(this::credit);
        }, () -> {});
    }

    private Set<UUID> record(Connection c, UUID actor, String actorName, String owner, Pos p, String action, int score) throws SQLException {
        Database.exec(c, "INSERT INTO raid_log (at,actor,actor_name,owner,action,world,x,y,z,material) VALUES (?,?,?,?,?,?,?,?,?,?)",
                System.currentTimeMillis(), actor.toString(), actorName, owner, action, p.world, p.x, p.y, p.z, p.material);
        var cfg = plugin.cfg("reputation");
        long now = System.currentTimeMillis(), window = cfg.getLong("raids.window-seconds") * 1000L;
        int radius = cfg.getInt("raids.area-radius");
        sessions.removeIf(s -> now - s.last > window);
        Session session = sessions.stream().filter(s -> s.owner.equals(owner) && s.world.equals(p.world)
                && Math.abs(s.x - p.x) <= radius && Math.abs(s.z - p.z) <= radius).findFirst().orElseGet(() -> {
            Session s = new Session();
            s.owner = owner;
            s.world = p.world;
            s.x = p.x;
            s.z = p.z;
            sessions.add(s);
            return s;
        });
        session.last = now;
        session.score += score;
        session.participants.add(actor);
        if (session.score < cfg.getInt("raids.threshold")) return Set.of();
        Set<UUID> fresh = new HashSet<>(session.participants);
        fresh.removeAll(session.credited);
        session.credited.addAll(fresh);
        return fresh;
    }

    private void credit(UUID uuid) {
        PlayerData d = plugin.data.get(uuid);
        if (d != null) {
            d.raids++;
            plugin.data.save(d);
        } else if (Bukkit.getPlayer(uuid) == null) {
            plugin.db.update("UPDATE players SET raids = raids + 1 WHERE uuid = ?", uuid.toString());
        }
    }

    /** Latest entries where the player is the raider or the owner. */
    public void logs(UUID player, java.util.function.Consumer<List<Log>> callback) {
        plugin.db.then(plugin.db.call(c -> Database.query(c,
                "SELECT at,actor_name,action,world,x,y,z,material FROM raid_log WHERE actor = ? OR owner = ? ORDER BY at DESC LIMIT 20",
                RaidModule::log, player.toString(), player.toString())), callback, () -> callback.accept(List.of()));
    }

    public void logsNear(String world, int x, int z, int radius, java.util.function.Consumer<List<Log>> callback) {
        plugin.db.then(plugin.db.call(c -> Database.query(c,
                "SELECT at,actor_name,action,world,x,y,z,material FROM raid_log WHERE world = ? AND x BETWEEN ? AND ? AND z BETWEEN ? AND ? ORDER BY at DESC LIMIT 20",
                RaidModule::log, world, x - radius, x + radius, z - radius, z + radius)), callback, () -> callback.accept(List.of()));
    }

    private static Log log(java.sql.ResultSet r) throws SQLException {
        return new Log(r.getLong(1), r.getString(2), r.getString(3), r.getString(4), r.getInt(5), r.getInt(6), r.getInt(7), r.getString(8));
    }
}
