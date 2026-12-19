package xyz.nexoria.cheatsmp.module;

import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.command.CommandNames;
import xyz.nexoria.cheatsmp.gui.Gui;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

/**
 * Rewards anyone can claim again after a wait: by default one every hour, day and week. Tiers, waits and
 * rewards are all under rewards.tiers in features.yml. The time of the last claim is kept on the player.
 */
public final class TimedRewards implements Listener {
    private final CheatSMPPlugin plugin;
    private final Map<UUID, Set<String>> told = new HashMap<>();

    public TimedRewards(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private ConfigurationSection tiers() {
        return plugin.cfg("features").getConfigurationSection("rewards.tiers");
    }

    public List<String> ids() {
        ConfigurationSection tiers = tiers();
        return tiers == null ? List.of() : new ArrayList<>(tiers.getKeys(false));
    }

    private ConfigurationSection tier(String id) {
        ConfigurationSection tiers = tiers();
        return tiers == null ? null : tiers.getConfigurationSection(id);
    }

    private NamespacedKey key(String id) {
        return new NamespacedKey(plugin, "reward_" + id.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_"));
    }

    /** How long a tier waits between claims; falls back to an hour if the config value makes no sense. */
    private long cooldown(ConfigurationSection tier) {
        long millis = Durations.parse(tier.getString("cooldown", "1h"));
        return millis > 0 ? millis : 3_600_000L;
    }

    private long last(Player p, String id) {
        Long value = p.getPersistentDataContainer().get(key(id), PersistentDataType.LONG);
        return value == null ? 0 : value;
    }

    /** Milliseconds until this tier can be claimed, 0 if it can be claimed now. */
    public long waitLeft(Player p, String id) {
        ConfigurationSection tier = tier(id);
        return tier == null ? Long.MAX_VALUE : Math.max(0, last(p, id) + cooldown(tier) - System.currentTimeMillis());
    }

    public int readyCount(Player p) {
        if (!plugin.enabled("rewards")) return 0;
        int ready = 0;
        for (String id : ids()) if (waitLeft(p, id) == 0) ready++;
        return ready;
    }

    private static String format(long millis) {
        long minutes = (millis + 59_999) / 60_000;
        if (minutes >= 1440) return minutes / 1440 + "d " + minutes % 1440 / 60 + "h";
        if (minutes >= 60) return minutes / 60 + "h " + minutes % 60 + "m";
        return Math.max(1, minutes) + "m";
    }

    private String describe(ConfigurationSection tier) {
        List<String> parts = new ArrayList<>();
        if (tier.getDouble("money") > 0) parts.add("$" + Board.MONEY.format(tier.getDouble("money")));
        parts.addAll(tier.getStringList("description"));
        return String.join(", ", parts);
    }

    // ---- claiming ----

    public void claim(Player p, String id) {
        if (!plugin.enabled("rewards")) { Text.send(plugin, p, "module-disabled"); return; }
        ConfigurationSection tier = tier(id);
        if (tier == null) { Text.send(plugin, p, "rewards-none"); return; }
        long wait = waitLeft(p, id);
        if (wait > 0) { Text.send(plugin, p, "rewards-wait", "name", tier.getString("name", id), "time", format(wait)); return; }
        // the time is saved first, so a reward can never be taken twice
        p.getPersistentDataContainer().set(key(id), PersistentDataType.LONG, System.currentTimeMillis());
        Set<String> seen = told.get(p.getUniqueId());
        if (seen != null) seen.remove(id);
        double money = tier.getDouble("money");
        if (money > 0 && plugin.hooks.hasEconomy()) plugin.hooks.deposit(p, money);
        for (String command : tier.getStringList("commands")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("{player}", p.getName()));
        }
        plugin.audit(p.getName() + " claimed reward " + id);
        Text.send(plugin, p, "rewards-claimed", "name", tier.getString("name", id), "reward", describe(tier));
    }

    // ---- the screen ----

    public void open(Player p) {
        if (!plugin.enabled("rewards")) { Text.send(plugin, p, "module-disabled"); return; }
        List<String> ids = ids();
        Gui.Page page = plugin.gui.page("Rewards", 3);
        int[] slots = ids.size() == 1 ? new int[]{13} : ids.size() == 2 ? new int[]{11, 15} : new int[]{11, 13, 15};
        for (int i = 0; i < Math.min(ids.size(), slots.length); i++) {
            String id = ids.get(i);
            ConfigurationSection tier = tier(id);
            if (tier == null) continue;
            long wait = waitLeft(p, id), cooldown = cooldown(tier);
            Material icon = Material.matchMaterial(tier.getString("icon", "CHEST"));
            List<String> lore = new ArrayList<>();
            lore.add("Every <white>" + format(cooldown));
            lore.add("");
            if (tier.getDouble("money") > 0) lore.add("Money <green>$" + Board.MONEY.format(tier.getDouble("money")));
            for (String line : tier.getStringList("description")) lore.add("<white>" + line);
            lore.add("");
            if (wait == 0) lore.add("<yellow>▸ Click to claim");
            else {
                lore.add(Gui.bar(cooldown - wait, cooldown));
                lore.add("<red>Ready in <white>" + format(wait));
            }
            String name = (wait == 0 ? "<green><bold>" : "<gray>") + tier.getString("name", id);
            page.button(slots[i], Gui.icon(icon == null ? Material.CHEST : icon, name, lore.toArray(String[]::new)), c -> {
                claim(p, id);
                Bukkit.getScheduler().runTaskLater(plugin, () -> open(p), 5L);
            });
        }
        if (ids.isEmpty()) page.set(13, Gui.icon(Material.BARRIER, "<gray>No rewards are set up"));
        page.button(22, Gui.back(), c -> plugin.hub.main(p));
        plugin.gui.show(p, page);
    }

    // ---- telling players ----

    private void remind(Player p) {
        if (!plugin.enabled("rewards") || !plugin.cfg("features").getBoolean("rewards.notify", true)) return;
        Set<String> seen = told.computeIfAbsent(p.getUniqueId(), k -> new HashSet<>());
        boolean fresh = false;
        int ready = 0;
        for (String id : ids()) {
            if (waitLeft(p, id) > 0) continue;
            ready++;
            if (seen.add(id)) fresh = true;
        }
        if (fresh) {
            p.sendMessage(Text.msg(plugin, "rewards-ready", "count", ready)
                    .clickEvent(ClickEvent.runCommand("/" + CommandNames.resolve("rewards"))));
        }
    }

    public void tickMinute() {
        for (Player p : Bukkit.getOnlinePlayers()) remind(p);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline()) remind(p); }, 100L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        told.remove(e.getPlayer().getUniqueId());
    }

    /** /rewards [claim <id>] */
    public void command(Player p, String[] a) {
        if (a.length == 2 && a[0].equalsIgnoreCase("claim")) claim(p, a[1].toLowerCase(Locale.ROOT));
        else if (plugin.enabled("gui")) open(p);
        else {
            for (String id : ids()) {
                ConfigurationSection tier = tier(id);
                long wait = waitLeft(p, id);
                if (tier != null) p.sendMessage(Text.mini("<gray>" + id + ": " + (wait == 0 ? "<green>ready" : "<red>in " + format(wait)) + " <dark_gray>(" + describe(tier) + ")"));
            }
        }
    }
}
