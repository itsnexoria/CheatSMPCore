package xyz.nexoria.cheatsmp.module;

import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Scoreboard;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.PlayerData;
import xyz.nexoria.cheatsmp.util.Text;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Sidebar, chat titles, login streaks, kill effects and the bounty tracker. */
public final class FunModule implements Listener {
    public static final List<String> EFFECTS = List.of("none", "lightning", "flame", "hearts", "totem");
    private record Track(UUID target, long until) {}

    private final CheatSMPPlugin plugin;
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private final Map<UUID, Track> tracks = new HashMap<>();
    private final Map<UUID, Component> titles = new ConcurrentHashMap<>(); // read by async chat

    public FunModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private NamespacedKey key(String name) {
        return new NamespacedKey(plugin, name);
    }

    public void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            String title = plugin.achievements.title(p);
            if (title.isEmpty()) titles.remove(p.getUniqueId()); else titles.put(p.getUniqueId(), Text.mini(title));
            sidebar(p);
            track(p);
        }
    }

    public void toggleSidebar(Player p) {
        var data = p.getPersistentDataContainer();
        if (data.has(key("nosidebar"))) data.remove(key("nosidebar"));
        else data.set(key("nosidebar"), PersistentDataType.BYTE, (byte) 1);
        sidebar(p);
    }

    private void sidebar(Player p) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (d == null || !plugin.enabled("scoreboard") || p.getPersistentDataContainer().has(key("nosidebar"))) {
            hide(p);
            return;
        }
        Scoreboard board = boards.computeIfAbsent(p.getUniqueId(), k -> Bukkit.getScoreboardManager().getNewScoreboard());
        var objective = board.getObjective("csm");
        if (objective == null) {
            objective = board.registerNewObjective("csm", org.bukkit.scoreboard.Criteria.DUMMY, Text.mini(plugin.cfg("more").getString("scoreboard.title", "CheatSMP")));
            objective.setDisplaySlot(DisplaySlot.SIDEBAR);
            objective.numberFormat(NumberFormat.blank());
        }
        Object[] vars = {"money", Board.MONEY.format(plugin.hooks.hasEconomy() ? plugin.hooks.balance(p) : d.money), "kills", d.kills,
                "deaths", d.deaths, "streak", d.streak, "bounty", Board.MONEY.format(plugin.bounties.total(p.getUniqueId()))};
        List<String> lines = plugin.cfg("more").getStringList("scoreboard.lines");
        for (int i = 0; i < Math.min(15, lines.size()); i++) {
            var score = objective.getScore("line" + i);
            score.setScore(15 - i);
            score.customName(Text.mini(lines.get(i), vars));
        }
        if (p.getScoreboard() != board) p.setScoreboard(board);
    }

    private void hide(Player p) {
        if (boards.remove(p.getUniqueId()) != null) p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
    }

    public void stopAll() {
        Bukkit.getOnlinePlayers().forEach(this::hide);
    }

    /** Only players with an active bounty can be tracked, and the reading is deliberately rough. */
    public void startTracking(Player p, Player target) {
        double fee = plugin.cfg("more").getDouble("tracker.fee");
        if (p.equals(target) || plugin.bounties.total(target.getUniqueId()) <= 0) { Text.send(plugin, p, "bounty-none"); return; }
        if (fee > 0 && (!plugin.hooks.hasEconomy() || !plugin.hooks.withdraw(p, fee))) { Text.send(plugin, p, "too-poor"); return; }
        tracks.put(p.getUniqueId(), new Track(target.getUniqueId(), System.currentTimeMillis() + plugin.cfg("more").getLong("tracker.minutes") * 60_000));
        Text.send(plugin, p, "done");
    }

    private void track(Player p) {
        Track t = tracks.get(p.getUniqueId());
        if (t == null) return;
        Player target = Bukkit.getPlayer(t.target);
        if (System.currentTimeMillis() > t.until || plugin.bounties.total(t.target) <= 0) { tracks.remove(p.getUniqueId()); return; }
        if (target == null || !target.getWorld().equals(p.getWorld()) || plugin.staff.vanished(target) || plugin.combat.tagged(p)) return;
        double dx = target.getLocation().getX() - p.getLocation().getX(), dz = target.getLocation().getZ() - p.getLocation().getZ();
        String[] compass = {"south", "south-west", "west", "north-west", "north", "north-east", "east", "south-east"};
        int sector = Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(-dx, dz)) / 45), 8);
        p.sendActionBar(Text.msg(plugin, "track", "player", target.getName(), "distance", Math.max(50, Math.round(Math.hypot(dx, dz) / 50) * 50),
                "direction", compass[sector]));
    }

    public void effect(Player p, String effect) {
        if (!EFFECTS.contains(effect)) { Text.send(plugin, p, "usage", "text", "/ckilleffect " + String.join("|", EFFECTS)); return; }
        p.getPersistentDataContainer().set(key("effect"), PersistentDataType.STRING, effect);
        Text.send(plugin, p, "done");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        Player killer = e.getPlayer().getKiller();
        if (killer == null || !plugin.enabled("killeffects")) return;
        Location at = e.getPlayer().getLocation().add(0, 1, 0);
        switch (killer.getPersistentDataContainer().getOrDefault(key("effect"), PersistentDataType.STRING, "none")) {
            case "lightning" -> at.getWorld().strikeLightningEffect(at);
            case "flame" -> at.getWorld().spawnParticle(Particle.FLAME, at, 120, 0.4, 0.8, 0.4, 0.08);
            case "hearts" -> at.getWorld().spawnParticle(Particle.HEART, at, 25, 0.6, 0.8, 0.6);
            case "totem" -> at.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, at, 100, 0.3, 0.6, 0.3, 0.4);
            default -> {}
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (!plugin.enabled("loginstreak") || !plugin.hooks.hasEconomy()) return;
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String[] last = p.getPersistentDataContainer().getOrDefault(key("login"), PersistentDataType.STRING, ":0").split(":");
        if (last[0].equals(today.toString())) return;
        int days = last[0].equals(today.minusDays(1).toString()) ? Integer.parseInt(last[1]) + 1 : 1;
        double money = plugin.cfg("more").getDouble("login-streak.money") * Math.min(days, plugin.cfg("more").getInt("login-streak.max-multiplier"));
        p.getPersistentDataContainer().set(key("login"), PersistentDataType.STRING, today + ":" + days);
        if (money > 0) {
            plugin.hooks.deposit(p, money);
            Text.send(plugin, p, "login-streak", "days", days, "money", money);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        boards.remove(id);
        tracks.remove(id);
        titles.remove(id);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        Component title = titles.get(e.getPlayer().getUniqueId());
        if (title == null) return;
        var previous = e.renderer();
        e.renderer((source, name, message, viewer) ->
                previous.render(source, title.append(Component.space()).append(name), message, viewer));
    }
}
