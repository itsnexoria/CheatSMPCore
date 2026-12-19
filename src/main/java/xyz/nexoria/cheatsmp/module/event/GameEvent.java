package xyz.nexoria.cheatsmp.module.event;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;

/** Main-thread only. tick() runs once a second while active. */
public abstract class GameEvent implements Listener {
    public final String id, module;
    protected final CheatSMPPlugin plugin;
    protected boolean active;
    protected int seconds;
    long waited;

    GameEvent(CheatSMPPlugin plugin, String id, String module) {
        this.plugin = plugin;
        this.id = id;
        this.module = module;
    }

    ConfigurationSection config() {
        ConfigurationSection section = plugin.cfg("events").getConfigurationSection(module);
        // an events.yml from an older version has no section for newer events
        return section != null ? section : plugin.cfg("events").createSection(module);
    }

    public boolean active() {
        return active;
    }

    /** Why this event cannot start right now (for example a location that was never set), or null if it can. */
    String problem() {
        return null;
    }

    /** Returns false if it cannot start (not configured, bad world, ...). */
    abstract boolean begin();

    abstract void tick();

    /** Must remove everything the event created; safe to call when inactive. */
    abstract void cleanup();

    boolean start() {
        if (active || !plugin.enabled(module)) return false;
        seconds = 0;
        active = begin();
        if (active) plugin.events.notifyStart(this);
        return active;
    }

    public void stop() {
        active = false;
        cleanup();
    }

    static BossBar bar() {
        return BossBar.bossBar(Component.empty(), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
    }

    static void hide(BossBar bar) {
        for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bar);
    }

    static float clamp(double v) {
        return (float) Math.max(0, Math.min(1, v));
    }
}
