package xyz.nexoria.cheatsmp.module.event;

import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.List;
import java.util.UUID;

final class Koth extends GameEvent {
    private final BossBar bar = bar();
    private Location hill, base, end;
    private int radius, held;
    private UUID holder;

    Koth(CheatSMPPlugin plugin) {
        super(plugin, "koth", "koth");
    }

    @Override
    String problem() {
        return Bukkit.getWorld(plugin.cfg("locations").getString("koth.world", "")) == null
                ? "the hill is not set: stand on it and run /csm koth set <radius>" : null;
    }

    @Override
    boolean begin() {
        var c = plugin.cfg("locations");
        World world = Bukkit.getWorld(c.getString("koth.world", ""));
        if (world == null) return false;
        hill = new Location(world, c.getDouble("koth.x"), c.getDouble("koth.y"), c.getDouble("koth.z"));
        radius = Math.max(2, c.getInt("koth.radius", 6));
        held = 0;
        holder = null;
        base = hill.clone();
        end = config().getBoolean("moving", true) && world.getName().equals(c.getString("koth.end.world"))
                ? new Location(world, c.getDouble("koth.end.x"), c.getDouble("koth.end.y"), c.getDouble("koth.end.z")) : null;
        Text.announce(plugin, "koth-start", "x", hill.getBlockX(), "z", hill.getBlockZ(), "world", world.getName());
        return true;
    }

    private boolean inside(Player p) {
        Location l = p.getLocation();
        double dx = l.getX() - hill.getX(), dz = l.getZ() - hill.getZ();
        return l.getWorld().equals(hill.getWorld()) && dx * dx + dz * dz <= (double) radius * radius && Math.abs(l.getY() - hill.getY()) <= 5
                && !p.isDead() && p.getGameMode() == GameMode.SURVIVAL && !plugin.protection.isProtected(p) && !plugin.staff.vanished(p);
    }

    @Override
    void tick() {
        int capture = Math.max(1, config().getInt("capture-seconds"));
        if (end != null && base.distanceSquared(end) > 1) {
            // moving hill: ping-pong between the two points
            double length = base.distance(end), travelled = seconds * config().getDouble("speed", 0.5) % (length * 2);
            double t = (travelled <= length ? travelled : length * 2 - travelled) / length;
            hill = base.clone().add(end.toVector().subtract(base.toVector()).multiply(t));
        }
        List<? extends Player> on = Bukkit.getOnlinePlayers().stream().filter(this::inside).toList();
        if (on.size() == 1) {
            if (!on.get(0).getUniqueId().equals(holder)) held = 0;
            holder = on.get(0).getUniqueId();
            held++;
        } else if (on.isEmpty()) {
            holder = null;
            held = 0;
        }
        Player leader = holder == null ? null : Bukkit.getPlayer(holder);
        bar.name(Text.msg(plugin, "koth-bar", "holder", on.size() > 1 ? "contested" : leader == null ? "unclaimed" : leader.getName(),
                "time", capture - held));
        bar.progress(clamp((double) held / capture));
        Bukkit.getOnlinePlayers().forEach(p -> p.showBossBar(bar));
        for (int i = 0; i < 32; i++) {
            double a = Math.PI * 2 * i / 32;
            hill.getWorld().spawnParticle(Particle.FLAME, hill.getX() + Math.cos(a) * radius, hill.getY() + 0.3, hill.getZ() + Math.sin(a) * radius, 1, 0, 0, 0, 0);
        }
        if (leader != null && held >= capture) {
            Text.announce(plugin, "koth-win", "player", leader.getName());
            Rewards.participation(plugin, leader, config().getConfigurationSection("reward"));
            plugin.quests.progress(leader, "KOTH", 1);
            stop();
        } else if (seconds >= config().getInt("timeout-seconds")) {
            Text.announce(plugin, "koth-end");
            stop();
        }
    }

    @Override
    void cleanup() {
        hide(bar);
    }
}
