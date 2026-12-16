package xyz.nexoria.cheatsmp.gui;

import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.PlayerData;
import xyz.nexoria.cheatsmp.module.Board;
import xyz.nexoria.cheatsmp.module.Rankings;

import java.util.*;

/** /leaderboards and /stats. */
public final class StatsMenus {
    private final CheatSMPPlugin plugin;
    private final Map<UUID, Long> cooldown = new HashMap<>();

    public StatsMenus(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    // each open runs a few dozen queries
    private boolean ready(Player p) {
        long now = System.currentTimeMillis();
        if (now < cooldown.getOrDefault(p.getUniqueId(), 0L)) return false;
        cooldown.put(p.getUniqueId(), now + 2000);
        return true;
    }

    private static String pretty(String id) {
        return switch (id) {
            case "kdr" -> "K/D ratio";
            case "beststreak" -> "Best streak";
            case "elo" -> "Duel rating";
            case "mined" -> "Blocks mined";
            default -> Character.toUpperCase(id.charAt(0)) + id.substring(1);
        };
    }

    private static String position(Rankings.Row row) {
        return row.rank() == 0 ? "<red>unranked" : "<green>#" + row.rank();
    }

    public void leaderboards(Player p) {
        if (!ready(p)) return;
        plugin.rankings.load(p.getUniqueId(), rows -> {
            if (!p.isOnline() || rows.isEmpty()) return;
            Gui.Page page = plugin.gui.page("Leaderboards", 6);
            int slot = 0;
            for (var row : rows) {
                if (slot >= 45) break;
                List<String> lore = new ArrayList<>(row.top());
                if (row.top().isEmpty()) lore.add("Nobody ranked yet");
                lore.add("");
                lore.add("<aqua>You: " + position(row) + " <gray>(" + row.value() + ")");
                page.set(slot++, Gui.icon(row.icon(), "<gold><bold>" + pretty(row.name()), lore.toArray(String[]::new)));
            }
            page.button(49, Gui.icon(Material.ARROW, "<red>\u00ab Main menu", "Return to the main menu"), c -> plugin.hub.main(p));
            plugin.gui.show(p, page);
        });
    }

    public void stats(Player viewer, String name) {
        if (!ready(viewer)) return;
        plugin.data.find(name, d -> {
            if (d == null) {
                xyz.nexoria.cheatsmp.util.Text.send(plugin, viewer, "unknown-player");
                return;
            }
            plugin.rankings.load(d.uuid, rows -> {
                if (viewer.isOnline() && !rows.isEmpty()) show(viewer, d, rows);
            });
        });
    }

    private void show(Player viewer, PlayerData d, List<Rankings.Row> rows) {
        Gui.Page page = plugin.gui.page("Stats: " + d.name, 6);
        Player target = Bukkit.getPlayer(d.uuid);
        // vanished staff look offline
        if (target != null && !viewer.canSee(target)) target = null;
        String title = target == null ? "" : plugin.achievements.title(target);
        ItemStack head = Gui.icon(Material.PLAYER_HEAD, "<yellow><bold>" + d.name,
                target == null ? "<red>Offline" : "<green>Online",
                "Playtime <white>" + Board.PLAYTIME.format(d.playtime),
                "Reputation <white>" + Board.title(plugin, d),
                "Title " + (title.isEmpty() ? "<white>none" : title));
        if (head.getItemMeta() instanceof SkullMeta skull) {
            skull.setOwningPlayer(Bukkit.getOfflinePlayer(d.uuid));
            head.setItemMeta(skull);
        }
        page.set(4, head);
        int slot = 9;
        for (var row : rows) {
            if (slot >= 45) break;
            page.set(slot++, Gui.icon(row.icon(), "<gold>" + pretty(row.name()), "Value <white>" + row.value(), "Position " + position(row)));
        }
        if (target != null) for (String[] text : plugin.rankings.textValues(target)) {
            if (slot >= 45) break;
            page.set(slot++, Gui.icon(Material.PAPER, "<gold>" + text[0], "<white>" + MiniMessage.miniMessage().escapeTags(text[1])));
        }
        page.button(48, Gui.icon(Material.BEACON, "<aqua>Leaderboards"), c -> {
            cooldown.remove(viewer.getUniqueId());
            leaderboards(viewer);
        });
        page.button(50, Gui.icon(Material.ARROW, "<red>\u00ab Main menu", "Return to the main menu"), c -> plugin.hub.main(viewer));
        plugin.gui.show(viewer, page);
    }
}
