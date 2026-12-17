package xyz.nexoria.cheatsmp.module.event;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.io.File;
import java.io.IOException;
import java.util.List;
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

    public record View(String id, String status) {}

    public List<View> views() {
        return events.stream().filter(e -> plugin.enabled(e.module)).map(e -> {
            long interval = e.config().getLong("interval-minutes") * 60;
            String status = e.active() ? "running" : e.problem() != null ? "needs setup" : interval <= 0 ? "staff-started" : e.waited >= interval ? "waiting for players"
                    : "in " + (interval - e.waited + 59) / 60 + "m";
            return new View(e.id, status);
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
        views().forEach(v -> to.sendMessage(Text.msg(plugin, "event-status", "event", v.id(), "status", v.status())));
    }

    public void stopAll() {
        events.forEach(GameEvent::stop);
        save();
    }
}
