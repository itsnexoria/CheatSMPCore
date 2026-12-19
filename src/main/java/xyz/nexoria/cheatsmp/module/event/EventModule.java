package xyz.nexoria.cheatsmp.module.event;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.logging.Level;

public final class EventModule {
    private final CheatSMPPlugin plugin;
    private final List<GameEvent> events;
    private final File stateFile;

    public EventModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
        this.events = List.of(new Koth(plugin), new Airdrop(plugin), new Boss(plugin),
                new BloodMoon(plugin), new Contest(plugin));
        events.forEach(e -> Bukkit.getPluginManager().registerEvents(e, plugin));
        // timers survive a restart, so events still happen on servers that restart often
        this.stateFile = new File(plugin.getDataFolder(), "events-state.yml");
        YamlConfiguration state = YamlConfiguration.loadConfiguration(stateFile);
        events.forEach(e -> e.waited = Math.max(0, state.getLong(e.id, 0)));
    }

    /** Runs once a second. One event failing must not stop the others. */
    public void tick() {
        for (GameEvent e : events) {
            try {
                step(e);
            } catch (RuntimeException ex) {
                plugin.getLogger().log(Level.SEVERE, "Event " + e.id + " failed and was stopped", ex);
                try { e.stop(); } catch (RuntimeException ignored) { /* already logged */ }
            }
        }
    }

    private void step(GameEvent e) {
        if (e.active()) {
            if (!plugin.enabled(e.module)) e.stop();
            else {
                e.seconds++;
                e.tick();
            }
            return;
        }
        long interval = e.config().getLong("interval-minutes") * 60;
        if (interval <= 0 || !plugin.enabled(e.module) || ++e.waited < interval) return;
        if (Bukkit.getOnlinePlayers().size() < e.config().getInt("min-players")) return;
        e.waited = 0;
        String problem = e.problem();
        if (problem != null) {
            plugin.getLogger().warning("Scheduled " + e.id + " was skipped: " + problem);
            return;
        }
        if (!e.start()) plugin.getLogger().warning("Scheduled " + e.id + " could not start");
    }

    public void save() {
        YamlConfiguration state = new YamlConfiguration();
        events.forEach(e -> state.set(e.id, e.waited));
        try {
            state.save(stateFile);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save events-state.yml: " + ex.getMessage());
        }
    }

    public void score(Player p, String type, int amount) {
        for (GameEvent e : events) if (e instanceof Contest c) c.score(p, type, amount);
    }

    public void killed(Player killer) {
        for (GameEvent e : events) if (e instanceof BloodMoon b && b.active()) b.reward(killer);
    }

    /** Starts or stops an event for staff. Returns null on success, otherwise the reason it did not work. */
    public String set(String id, boolean start) {
        for (GameEvent e : events) {
            if (!e.id.equals(id) && !e.module.equals(id)) continue;
            if (!start) {
                e.stop();
                return null;
            }
            if (!plugin.enabled(e.module)) return "the " + e.module + " module is turned off in modules.yml";
            if (e.active()) return "it is already running";
            String problem = e.problem();
            if (problem != null) return problem;
            return e.start() ? null : "it could not find a place to start";
        }
        return "unknown event (koth, airdrop, boss, bloodmoon, contest)";
    }

    public record View(String id, String status, String problem) {}

    public List<View> views() {
        return events.stream().filter(e -> plugin.enabled(e.module)).map(e -> {
            long interval = e.config().getLong("interval-minutes") * 60;
            String status = e.active() ? "running" : e.problem() != null ? "needs setup" : interval <= 0 ? "staff-started" : e.waited >= interval ? "waiting for players"
                    : "in " + (interval - e.waited + 59) / 60 + "m";
            return new View(e.id, status, e.problem());
        }).toList();
    }

    /** Minutes until each scheduled event starts, for the ones waiting on their timer. */
    public java.util.Map<String, Long> upcoming() {
        java.util.Map<String, Long> out = new java.util.LinkedHashMap<>();
        for (GameEvent e : events) {
            long interval = e.config().getLong("interval-minutes") * 60;
            if (e.active() || interval <= 0 || !plugin.enabled(e.module) || e.waited >= interval) continue;
            out.put(e.id, (interval - e.waited + 59) / 60);
        }
        return out;
    }

    public void status(CommandSender to) {
        boolean staff = to.hasPermission("cheatsmp.admin.events");
        views().forEach(v -> to.sendMessage(Text.msg(plugin, "event-status", "event", v.id(),
                "status", v.status() + (staff && v.problem() != null ? " - " + v.problem() : ""))));
    }

    // ---- signups: opt in to alerts for an event ----

    private NamespacedKey signupKey() {
        return new NamespacedKey(plugin, "event_signups");
    }

    public List<String> ids() {
        return events.stream().map(e -> e.id).toList();
    }

    public Set<String> signups(Player p) {
        String raw = p.getPersistentDataContainer().get(signupKey(), PersistentDataType.STRING);
        return raw == null || raw.isEmpty() ? new HashSet<>() : new HashSet<>(Arrays.asList(raw.split(",")));
    }

    /** Returns true if the player is signed up afterwards. */
    public boolean toggleSignup(Player p, String id) {
        Set<String> set = signups(p);
        boolean on = set.add(id);
        if (!on) set.remove(id);
        p.getPersistentDataContainer().set(signupKey(), PersistentDataType.STRING, String.join(",", set));
        return on;
    }

    /** /events signup [event] */
    public void signupCommand(Player p, String id) {
        if (id == null) {
            Set<String> mine = signups(p);
            Text.send(plugin, p, "event-signup-list", "events", mine.isEmpty() ? "none" : String.join(", ", mine), "all", String.join(", ", ids()));
            return;
        }
        String event = id.toLowerCase(Locale.ROOT);
        if (!ids().contains(event)) { Text.send(plugin, p, "event-signup-unknown", "all", String.join(", ", ids())); return; }
        Text.send(plugin, p, toggleSignup(p, event) ? "event-signup-on" : "event-signup-off", "event", event);
    }

    private void ping(Player p) {
        String name = plugin.cfg("events").getString("signup.sound", "entity.experience_orb.pickup");
        if (!name.isEmpty() && Key.parseable(name)) p.playSound(net.kyori.adventure.sound.Sound.sound(Key.key(name), net.kyori.adventure.sound.Sound.Source.MASTER, 1f, 1f));
    }

    /** Title, sound and a message for everyone signed up, the moment an event starts. */
    void notifyStart(GameEvent e) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!signups(p).contains(e.id)) continue;
            p.showTitle(Title.title(Component.text(e.id.toUpperCase(Locale.ROOT), net.kyori.adventure.text.format.NamedTextColor.GOLD),
                    Component.text("is starting now", net.kyori.adventure.text.format.NamedTextColor.GRAY)));
            Text.send(plugin, p, "event-signup-start", "event", e.id);
            ping(p);
        }
    }

    private final Map<String, Long> reminded = new HashMap<>();

    /** Once a minute: remind signed-up players before a scheduled event. */
    public void tickMinute() {
        List<Integer> marks = plugin.cfg("events").getIntegerList("signup.remind-minutes");
        if (marks.isEmpty()) return;
        upcoming().forEach((id, left) -> {
            if (!marks.contains((int) (long) left) || Objects.equals(reminded.get(id), left)) return;
            reminded.put(id, left);
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!signups(p).contains(id)) continue;
                Text.send(plugin, p, "event-signup-reminder", "event", id, "minutes", left);
                ping(p);
            }
        });
    }

    public void stopAll() {
        events.forEach(GameEvent::stop);
        save();
    }
}
