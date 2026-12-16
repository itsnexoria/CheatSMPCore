package xyz.nexoria.cheatsmp.module.event;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.List;

public final class EventModule {
    private final CheatSMPPlugin plugin;
    private final List<GameEvent> events;

    public EventModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
        this.events = List.of(new Koth(plugin), new Airdrop(plugin), new Boss(plugin),
                new BloodMoon(plugin), new Contest(plugin));
        events.forEach(e -> Bukkit.getPluginManager().registerEvents(e, plugin));
    }

    public void tick() {
        for (GameEvent e : events) {
            if (e.active()) {
                if (!plugin.enabled(e.module)) e.stop();
                else {
                    e.seconds++;
                    e.tick();
                }
                continue;
            }
            long interval = e.config().getLong("interval-minutes") * 60;
            if (interval <= 0 || !plugin.enabled(e.module) || ++e.waited < interval) continue;
            if (Bukkit.getOnlinePlayers().size() < e.config().getInt("min-players")) continue;
            e.waited = 0;
            e.start();
        }
    }

    public void score(Player p, String type, int amount) {
        for (GameEvent e : events) if (e instanceof Contest c) c.score(p, type, amount);
    }

    public void killed(Player killer) {
        for (GameEvent e : events) if (e instanceof BloodMoon b && b.active()) b.reward(killer);
    }

    public boolean set(String id, boolean start) {
        for (GameEvent e : events) {
            if (!e.id.equals(id)) continue;
            if (start) return e.start();
            e.stop();
            return true;
        }
        return false;
    }

    public record View(String id, String status) {}

    public List<View> views() {
        return events.stream().filter(e -> plugin.enabled(e.module)).map(e -> {
            long interval = e.config().getLong("interval-minutes") * 60;
            String status = e.active() ? "running" : interval <= 0 ? "staff-started" : e.waited >= interval ? "waiting for players"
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
    }
}
