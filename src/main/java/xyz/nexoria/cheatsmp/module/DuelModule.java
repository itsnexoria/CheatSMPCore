package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

/**
 * Arena duels are sealed off. In-place duels (no arena) give no immunity and no teleport, otherwise
 * starting one would be a way to escape death or attackers.
 */
public final class DuelModule implements Listener {
    private record Request(UUID from, double wager, String kit, long expires) {}
    private static final class Duel {
        UUID a, b;
        Location backA, backB, spotA, spotB;
        double healthA, healthB;
        double wager;
        String kit;
        boolean arena;
        List<String> escrow;
        int seconds;
        // tournament matches: no rematch prompt or broadcast, and the tournament hears the result
        java.util.function.Consumer<UUID> onEnd;
        boolean quiet, ended;
    }

    private final CheatSMPPlugin plugin;
    private final Map<UUID, Request> requests = new HashMap<>(); // keyed by challenged player
    private final Map<UUID, Duel> duels = new HashMap<>();
    private final Set<UUID> starting = new HashSet<>();
    private boolean moving;
    private final Map<UUID, Request> rematches = new HashMap<>(); // keyed by player, "from" is the opponent
    private final AntiFarm rated = new AntiFarm();

    public DuelModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    /** True while duelling in the configured arena. */
    public boolean inArena(Player p) {
        Duel d = duels.get(p.getUniqueId());
        return d != null && d.arena;
    }

    public boolean inDuel(Player p) {
        return duels.containsKey(p.getUniqueId());
    }

    private boolean free(Player p) {
        return !inDuel(p) && !starting.contains(p.getUniqueId()) && !p.isDead() && !plugin.combat.tagged(p)
                && !plugin.protection.isProtected(p) && !plugin.zones.isSafe(p.getLocation());
    }

    public void challenge(Player from, Player to, double wager, String kit) {
        double max = plugin.cfg("extras").getDouble("duels.max-wager");
        if (!(wager >= 0 && wager <= max)) { Text.send(plugin, from, "amount-range", "min", 0, "max", max); return; }
        if (from.equals(to) || !free(from) || !free(to) || (!kit.isEmpty() && !plugin.duelExtras.kits().contains(kit))) { Text.send(plugin, from, "busy"); return; }
        requests.put(to.getUniqueId(), new Request(from.getUniqueId(), Math.floor(wager), kit, System.currentTimeMillis() + 60_000));
        Text.send(plugin, to, "duel-request", "player", from.getName() + (kit.isEmpty() ? "" : " [" + kit + " kit]"), "amount", Math.floor(wager));
        if (!kit.isEmpty()) Text.send(plugin, to, "usage", "text", "/cduel accept " + from.getName());
        Text.send(plugin, from, "duel-sent");
    }

    public void accept(Player b, Player a) {
        Request r = requests.get(b.getUniqueId());
        if (r == null || !r.from.equals(a.getUniqueId()) || r.expires < System.currentTimeMillis() || !free(a) || !free(b)) {
            Text.send(plugin, b, "busy");
            return;
        }
        requests.remove(b.getUniqueId());
        if (r.wager <= 0) { start(a, b, 0, r.kit, List.of()); return; }
        starting.add(a.getUniqueId());
        starting.add(b.getUniqueId());
        Runnable release = () -> { starting.remove(a.getUniqueId()); starting.remove(b.getUniqueId()); };
        plugin.wallet.hold(a, r.wager, first -> plugin.wallet.hold(b, r.wager, second -> {
            release.run();
            if (a.isOnline() && b.isOnline() && free(a) && free(b)) start(a, b, r.wager, r.kit, List.of(first, second));
            else {
                plugin.wallet.pay(List.of(first), a.getUniqueId(), r.wager);
                plugin.wallet.pay(List.of(second), b.getUniqueId(), r.wager);
            }
        }, () -> {
            release.run();
            plugin.wallet.pay(List.of(first), a.getUniqueId(), r.wager);
        }), release);
    }

    private Location arena(String side) {
        var c = plugin.cfg("locations");
        var world = Bukkit.getWorld(c.getString("duel." + side + ".world", ""));
        return world == null ? null : new Location(world, c.getDouble("duel." + side + ".x"), c.getDouble("duel." + side + ".y"), c.getDouble("duel." + side + ".z"));
    }

    public void rematch(Player p) {
        Request last = rematches.get(p.getUniqueId());
        Player other = last == null || last.expires < System.currentTimeMillis() ? null : Bukkit.getPlayer(last.from);
        if (other == null) { Text.send(plugin, p, "busy"); return; }
        Request waiting = requests.get(p.getUniqueId());
        if (waiting != null && waiting.from.equals(last.from)) accept(p, other);
        else challenge(p, other, last.wager, last.kit);
    }

    private void start(Player a, Player b, double wager, String kit, List<String> escrow) {
        start(a, b, wager, kit, escrow, null);
    }

    /** True if both locations of the duel arena are set up. */
    public boolean arenaReady() {
        return arena("a") != null && arena("b") != null;
    }

    /**
     * Starts a tournament match in the arena. onEnd gets the winner, or null for a draw.
     * Returns false if it could not start (someone is already in a duel, dead or offline).
     */
    public boolean startMatch(Player a, Player b, String kit, java.util.function.Consumer<UUID> onEnd) {
        if (!arenaReady() || inDuel(a) || inDuel(b) || starting.contains(a.getUniqueId()) || starting.contains(b.getUniqueId())
                || a.isDead() || b.isDead() || a.equals(b)) return false;
        plugin.combat.clear(a);
        plugin.combat.clear(b);
        return start(a, b, 0, kit, List.of(), onEnd);
    }

    /** Ends the duel this player is in as a draw, for example when a tournament is cancelled. */
    public void cancelMatch(UUID player) {
        Duel d = duels.get(player);
        if (d != null) end(d, null);
    }

    private boolean start(Player a, Player b, double wager, String kit, List<String> escrow, java.util.function.Consumer<UUID> onEnd) {
        Duel d = new Duel();
        d.onEnd = onEnd;
        d.quiet = onEnd != null;
        d.a = a.getUniqueId();
        d.b = b.getUniqueId();
        d.wager = wager;
        d.escrow = escrow;
        d.kit = kit;
        d.backA = a.getLocation();
        d.backB = b.getLocation();
        d.healthA = a.getHealth();
        d.healthB = b.getHealth();
        Location one = arena("a"), two = arena("b");
        moving = true;
        d.arena = one != null && two != null;
        d.spotA = one;
        d.spotB = two;
        if (d.arena) {
            a.teleport(one);
            b.teleport(two);
        }
        moving = false;
        if (!kit.isEmpty() && !(plugin.duelExtras.equip(a, kit) && plugin.duelExtras.equip(b, kit))) {
            plugin.duelExtras.restore(a);
            plugin.duelExtras.restore(b);
            sendBack(d, d.a);
            sendBack(d, d.b);
            if (wager > 0) {
                plugin.wallet.pay(List.of(escrow.get(0)), d.a, wager);
                plugin.wallet.pay(List.of(escrow.get(1)), d.b, wager);
            }
            return false;
        }
        duels.put(d.a, d);
        duels.put(d.b, d);
        Text.send(plugin, a, "duel-start", "player", b.getName());
        Text.send(plugin, b, "duel-start", "player", a.getName());
        return true;
    }

    /** winner == null is a draw. */
    private void end(Duel d, UUID winner) {
        if (d.ended) return;
        d.ended = true;
        finish(d, winner);
        if (d.onEnd != null) d.onEnd.accept(winner);
    }

    private void finish(Duel d, UUID winner) {
        duels.remove(d.a);
        duels.remove(d.b);
        sendBack(d, d.a);
        sendBack(d, d.b);
        for (UUID id : new UUID[]{d.a, d.b}) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            plugin.duelExtras.restore(p);
            if (d.quiet) continue;
            rematches.put(id, new Request(id.equals(d.a) ? d.b : d.a, d.wager, d.kit, System.currentTimeMillis() + 60_000));
            p.sendMessage(Text.msg(plugin, "rematch"));
        }
        if (winner == null) {
            if (d.wager > 0) {
                plugin.wallet.pay(List.of(d.escrow.get(0)), d.a, d.wager);
                plugin.wallet.pay(List.of(d.escrow.get(1)), d.b, d.wager);
            }
            for (UUID id : new UUID[]{d.a, d.b}) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) Text.send(plugin, p, "duel-draw");
            }
            return;
        }
        double prize = d.wager * 2 * (1 - plugin.cfg("extras").getDouble("duels.tax-percent") / 100);
        if (d.wager > 0) plugin.wallet.pay(d.escrow, winner, prize);
        Player won = Bukkit.getPlayer(winner);
        UUID loser = winner.equals(d.a) ? d.b : d.a;
        boolean counted = rate(winner, loser);
        if (!d.quiet) Text.broadcast(plugin, "duel-win", "winner", Bukkit.getOfflinePlayer(winner).getName(), "loser", Bukkit.getOfflinePlayer(loser).getName(), "amount", prize);
        // uncounted wins (same address, repeat pair) give no quest or team progress
        if (won != null && counted) plugin.quests.progress(won, "DUEL", 1);
    }

    // one rated result per pair per hour, never between accounts on one address
    private boolean rate(UUID winner, UUID loser) {
        var w = plugin.data.get(winner);
        var l = plugin.data.get(loser);
        Player a = Bukkit.getPlayer(winner), b = Bukkit.getPlayer(loser);
        if (w == null || l == null || a == null || b == null || a.getAddress() == null || b.getAddress() == null
                || a.getAddress().getAddress().equals(b.getAddress().getAddress())
                || !rated.tryCount(winner, loser, System.currentTimeMillis(), 3_600_000)) return false;
        int change = Elo.gain(w.elo, l.elo);
        w.elo += change;
        l.elo -= change;
        plugin.data.save(w);
        plugin.data.save(l);
        Text.send(plugin, a, "elo", "elo", w.elo, "change", "+" + change);
        Text.send(plugin, b, "elo", "elo", l.elo, "change", "-" + change);
        return true;
    }

    /** Only arena duels move or heal anyone: back to where they were, with the health they had. */
    private void sendBack(Duel d, UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (!d.arena || p == null || p.isDead()) return;
        moving = true;
        p.teleport(id.equals(d.a) ? d.backA : d.backB);
        p.setFireTicks(0);
        p.setHealth(Math.max(1, Math.min(id.equals(d.a) ? d.healthA : d.healthB,
                p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue())));
        moving = false;
    }

    private void confine(Duel d, UUID id, Location spot) {
        Player p = Bukkit.getPlayer(id);
        if (p == null || (p.getWorld().equals(spot.getWorld()) && p.getLocation().distanceSquared(spot) <= 60 * 60)) return;
        moving = true;
        p.teleport(spot);
        moving = false;
    }

    public void tick() {
        for (Duel d : new HashSet<>(duels.values())) {
            if (++d.seconds >= plugin.cfg("extras").getInt("duels.timeout-seconds")) end(d, null);
            else if (d.arena) {
                confine(d, d.a, d.spotA);
                confine(d, d.b, d.spotB);
            }
        }
    }

    public void stopAll() {
        // wagers stay in escrow and are refunded on the next start
        for (Duel d : new HashSet<>(duels.values())) {
            sendBack(d, d.a);
            sendBack(d, d.b);
        }
        duels.clear();
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onOutsider(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim) || !(e.getDamageSource().getCausingEntity() instanceof Player attacker)
                || attacker.equals(victim)) return;
        Duel theirs = duels.get(victim.getUniqueId()), mine = duels.get(attacker.getUniqueId());
        if (theirs == mine) return;
        if ((theirs != null && theirs.arena) || (mine != null && mine.arena)) {
            e.setCancelled(true);
            return;
        }
        // in-place duels end as a draw and the hit lands
        if (theirs != null) end(theirs, null);
        if (mine != null) end(mine, null);
    }

    public boolean opponents(Player a, Player b) {
        Duel d = duels.get(a.getUniqueId());
        return d != null && d == duels.get(b.getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLethal(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Duel d = duels.get(p.getUniqueId());
        if (d == null || e.getFinalDamage() < p.getHealth()) return;
        boolean byOpponent = e.getDamageSource().getCausingEntity() instanceof Player by && !by.equals(p) && opponents(p, by);
        if (!d.arena && !byOpponent) {
            end(d, null); // falls, lava and mobs still kill outside an arena
            return;
        }
        e.setCancelled(true);
        end(d, p.getUniqueId().equals(d.a) ? d.b : d.a);
    }

    // /kill and other deaths that bypass damage
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent e) {
        Duel d = duels.get(e.getPlayer().getUniqueId());
        if (d == null) return;
        if (plugin.duelExtras.usingKit(e.getPlayer())) {
            // before end() restores the real inventory: kit items must not drop, real items must stay
            e.getDrops().clear();
            e.setKeepInventory(true);
        }
        end(d, e.getPlayer().getUniqueId().equals(d.a) ? d.b : d.a);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        requests.remove(id);
        Duel d = duels.get(id);
        if (d == null) return;
        end(d, id.equals(d.a) ? d.b : d.a);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        // pearls and chorus stay usable; command and plugin teleports would escape the fight
        var cause = e.getCause();
        if (!moving && inDuel(e.getPlayer()) && (cause == PlayerTeleportEvent.TeleportCause.COMMAND
                || cause == PlayerTeleportEvent.TeleportCause.PLUGIN || cause == PlayerTeleportEvent.TeleportCause.SPECTATE)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (inDuel(e.getPlayer())) {
            e.setCancelled(true);
            Text.send(plugin, e.getPlayer(), "busy");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (inDuel(e.getPlayer())) e.setCancelled(true);
    }
}
