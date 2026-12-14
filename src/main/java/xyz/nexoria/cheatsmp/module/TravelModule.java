package xyz.nexoria.cheatsmp.module;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/** Homes, TPA and RTP, all behind one warmup that movement, damage or combat cancels. */
public final class TravelModule implements Listener {
    private record Warmup(Location from, Supplier<Location> to, long at) {}
    private record Request(UUID from, long expires) {}

    private final CheatSMPPlugin plugin;
    private final Map<UUID, Warmup> warmups = new HashMap<>();
    private final Map<UUID, Request> requests = new HashMap<>();
    private final Map<UUID, Long> rtpCooldown = new HashMap<>();

    public TravelModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    /** to may return null to cancel (for example when the target player left). */
    public void teleport(Player p, Supplier<Location> to) {
        if (plugin.combat.tagged(p) || plugin.duels.inDuel(p) || plugin.staff.frozen(p)) { Text.send(plugin, p, "busy"); return; }
        int seconds = plugin.cfg("more").getInt("travel.warmup-seconds");
        warmups.put(p.getUniqueId(), new Warmup(p.getLocation(), to, System.currentTimeMillis() + seconds * 1000L));
        if (seconds > 0) Text.send(plugin, p, "warmup", "seconds", seconds);
    }

    public void tick() {
        long now = System.currentTimeMillis();
        for (var entry : List.copyOf(warmups.entrySet())) {
            Player p = Bukkit.getPlayer(entry.getKey());
            Warmup w = entry.getValue();
            if (p == null) { warmups.remove(entry.getKey()); continue; }
            boolean moved = !p.getWorld().equals(w.from.getWorld()) || p.getLocation().distanceSquared(w.from) > 1;
            if (moved || plugin.combat.tagged(p) || plugin.duels.inDuel(p)) {
                warmups.remove(entry.getKey());
                Text.send(plugin, p, "warmup-cancel");
            } else if (now >= w.at) {
                warmups.remove(entry.getKey());
                Location to = w.to.get();
                if (to == null) { Text.send(plugin, p, "warmup-cancel"); continue; }
                double fee = plugin.hooks.hasEconomy() ? plugin.extras.fee() : 0;
                if (fee > 0 && !plugin.hooks.withdraw(p, fee)) { Text.send(plugin, p, "too-poor"); continue; }
                p.teleportAsync(to).thenAccept(moved1 -> Bukkit.getScheduler().runTask(plugin, () -> {
                    if (fee <= 0) return;
                    if (moved1) Text.send(plugin, p, "fee", "amount", fee);
                    else plugin.hooks.deposit(p, fee); // another plugin or combat tag blocked it
                }));
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && warmups.remove(p.getUniqueId()) != null) Text.send(plugin, p, "warmup-cancel");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        warmups.remove(e.getPlayer().getUniqueId());
        requests.remove(e.getPlayer().getUniqueId());
    }

    // homes: "name;world;x;y;z;yaw;pitch" joined with |
    private NamespacedKey key() {
        return new NamespacedKey(plugin, "homes");
    }

    private Map<String, String> homes(Player p) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String home : p.getPersistentDataContainer().getOrDefault(key(), PersistentDataType.STRING, "").split("\\|")) {
            int split = home.indexOf(';');
            if (split > 0) out.put(home.substring(0, split), home.substring(split + 1));
        }
        return out;
    }

    private void store(Player p, Map<String, String> homes) {
        p.getPersistentDataContainer().set(key(), PersistentDataType.STRING,
                String.join("|", homes.entrySet().stream().map(e -> e.getKey() + ";" + e.getValue()).toList()));
    }

    public List<String> homeNames(Player p) {
        return List.copyOf(homes(p).keySet());
    }

    public void setHome(Player p, String name) {
        Map<String, String> homes = homes(p);
        if (!name.matches("[a-z0-9_]{1,16}") || (!homes.containsKey(name) && homes.size() >= plugin.cfg("more").getInt("travel.max-homes"))) {
            Text.send(plugin, p, "home-limit");
            return;
        }
        Location l = p.getLocation();
        homes.put(name, l.getWorld().getName() + ";" + l.getX() + ";" + l.getY() + ";" + l.getZ() + ";" + l.getYaw() + ";" + l.getPitch());
        store(p, homes);
        Text.send(plugin, p, "home-set", "name", name);
    }

    public void delHome(Player p, String name) {
        Map<String, String> homes = homes(p);
        if (homes.remove(name) == null) Text.send(plugin, p, "home-none", "list", String.join(", ", homes.keySet()));
        else {
            store(p, homes);
            Text.send(plugin, p, "done");
        }
    }

    public void home(Player p, String name) {
        String raw = homes(p).get(name);
        String[] s = raw == null ? null : raw.split(";");
        World world = s == null ? null : Bukkit.getWorld(s[0]);
        if (world == null) { Text.send(plugin, p, "home-none", "list", String.join(", ", homeNames(p))); return; }
        Location to = new Location(world, Double.parseDouble(s[1]), Double.parseDouble(s[2]), Double.parseDouble(s[3]),
                Float.parseFloat(s[4]), Float.parseFloat(s[5]));
        teleport(p, () -> to);
    }

    public void request(Player from, Player to) {
        if (from.equals(to)) return;
        requests.put(to.getUniqueId(), new Request(from.getUniqueId(), System.currentTimeMillis() + 60_000));
        Text.send(plugin, to, "tpa-request", "player", from.getName());
        Text.send(plugin, from, "tpa-sent");
    }

    public void answer(Player target, boolean accept) {
        Request r = requests.remove(target.getUniqueId());
        Player from = r == null || r.expires < System.currentTimeMillis() ? null : Bukkit.getPlayer(r.from);
        if (from == null) { Text.send(plugin, target, "busy"); return; }
        if (accept) teleport(from, () -> target.isOnline() && !plugin.combat.tagged(target) && !plugin.staff.vanished(target) ? target.getLocation() : null);
        Text.send(plugin, target, "done");
    }

    public void random(Player p) {
        if (System.currentTimeMillis() < rtpCooldown.getOrDefault(p.getUniqueId(), 0L) || p.getWorld().getEnvironment() != World.Environment.NORMAL) {
            Text.send(plugin, p, "busy");
            return;
        }
        rtpCooldown.put(p.getUniqueId(), System.currentTimeMillis() + plugin.cfg("more").getLong("travel.rtp-cooldown-seconds") * 1000);
        search(p, p.getWorld(), 10);
    }

    private void search(Player p, World world, int attempts) {
        int radius = Math.max(16, plugin.cfg("more").getInt("travel.rtp-radius"));
        var random = ThreadLocalRandom.current();
        int x = random.nextInt(-radius, radius), z = random.nextInt(-radius, radius);
        world.getChunkAtAsync(x >> 4, z >> 4).thenAccept(chunk -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline()) return;
            var ground = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (ground.getType().isSolid() && ground.getType() != Material.MAGMA_BLOCK && world.getWorldBorder().isInside(ground.getLocation())) {
                Location to = ground.getLocation().add(0.5, 1, 0.5);
                teleport(p, () -> to);
            } else if (attempts > 1) search(p, world, attempts - 1);
            else Text.send(plugin, p, "warmup-cancel");
        }));
    }
}
