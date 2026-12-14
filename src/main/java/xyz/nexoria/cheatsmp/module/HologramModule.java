package xyz.nexoria.cheatsmp.module;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

/** Leaderboard TextDisplays stored in locations.yml; the entities are never saved to the world. */
public final class HologramModule {
    private final CheatSMPPlugin plugin;
    private final Map<String, TextDisplay> shown = new HashMap<>();

    public HologramModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private ConfigurationSection all() {
        var c = plugin.cfg("locations");
        var s = c.getConfigurationSection("holograms");
        return s != null ? s : c.createSection("holograms");
    }

    public void create(Board board, Location l) {
        var s = all().createSection(board.id());
        s.set("world", l.getWorld().getName());
        s.set("x", l.getX());
        s.set("y", l.getY() + 1.5);
        s.set("z", l.getZ());
        remove(board.id());
        plugin.saveLocations();
        refresh();
    }

    public void delete(Board board) {
        all().set(board.id(), null);
        remove(board.id());
        plugin.saveLocations();
    }

    private void remove(String id) {
        TextDisplay old = shown.remove(id);
        if (old != null) old.remove();
    }

    public void refresh() {
        if (!plugin.enabled("holograms")) { stopAll(); return; }
        for (String id : all().getKeys(false)) {
            var s = all().getConfigurationSection(id);
            Board board = Board.parse(id);
            World world = s == null ? null : Bukkit.getWorld(s.getString("world", ""));
            if (board == null || world == null) continue;
            Location at = new Location(world, s.getDouble("x"), s.getDouble("y"), s.getDouble("z"));
            if (!world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) continue;
            TextDisplay display = shown.get(id);
            if (display == null || !display.isValid()) {
                display = world.spawn(at, TextDisplay.class, d -> {
                    d.setPersistent(false);
                    d.setBillboard(Display.Billboard.CENTER);
                });
                shown.put(id, display);
            }
            Component text = Text.msg(plugin, "leaderboard-title", "type", id);
            int rank = 1;
            for (var e : plugin.stats.top(board)) {
                text = text.appendNewline().append(Text.msg(plugin, "leaderboard-line", "rank", rank++, "player", e.name(), "value", board.format(e.value())));
            }
            display.text(text);
        }
    }

    public void stopAll() {
        shown.values().forEach(TextDisplay::remove);
        shown.clear();
    }
}
