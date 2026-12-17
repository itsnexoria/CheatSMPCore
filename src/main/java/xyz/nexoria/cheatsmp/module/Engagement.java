package xyz.nexoria.cheatsmp.module;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Statistic;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.command.CommandNames;
import xyz.nexoria.cheatsmp.gui.Gui;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

/** New-player guide, scheduled announcements, the playtime reward track and fishing/exploring objectives. */
public final class Engagement implements Listener {
    private static final int RECENT_CHUNKS = 16;

    private final CheatSMPPlugin plugin;
    private final NamespacedKey claimedKey, seededKey;
    private final Map<UUID, ArrayDeque<Long>> chunks = new HashMap<>();
    private final Map<String, Long> reminded = new HashMap<>();
    private int minutes, rotation;

    public Engagement(CheatSMPPlugin plugin) {
        this.plugin = plugin;
        this.claimedKey = new NamespacedKey(plugin, "playtime_claimed");
        this.seededKey = new NamespacedKey(plugin, "playtime_seeded");
    }

    private ConfigurationSection config() {
        return plugin.cfg("features");
    }

    // ---- guide ----

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (plugin.enabled("guide") && !p.hasPlayedBefore() && config().getBoolean("guide.on-first-join", true)) {
            long delay = Math.max(1, config().getLong("guide.delay-seconds", 5)) * 20L;
            Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline()) guide(p); }, delay);
        }
        // report updates that arrived while the player was offline
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline()) plugin.staff.deliverReportUpdates(p); plugin.appeals.deliver(p); }, 100L);
    }

    public void guide(Player p) {
        if (!plugin.enabled("guide")) { Text.send(plugin, p, "module-disabled"); return; }
        p.sendMessage(Text.mini(config().getString("guide.title", "")));
        for (Map<?, ?> tip : config().getMapList("guide.tips")) {
            String text = Objects.toString(tip.get("text"), ""), command = Objects.toString(tip.get("command"), ""), hover = Objects.toString(tip.get("hover"), "");
            Component line = Text.mini(text);
            if (!command.isEmpty()) line = line.clickEvent(ClickEvent.runCommand("/" + CommandNames.resolve(command)));
            if (!hover.isEmpty()) line = line.hoverEvent(HoverEvent.showText(Text.mini("<gray>" + hover)));
            p.sendMessage(line);
        }
    }

    /** The same tips as /guide, as a menu: click one to try it. */
    public void guideMenu(Player p) {
        if (!plugin.enabled("guide")) { Text.send(plugin, p, "module-disabled"); return; }
        Gui.Page page = plugin.gui.page("Guide", 4);
        page.set(4, Gui.icon(Material.BOOK, config().getString("guide.menu-title", "<gold><bold>New here?"), "Click a tip to try it"));
        List<Map<?, ?>> tips = config().getMapList("guide.tips");
        for (int i = 0; i < Math.min(14, tips.size()); i++) {
            Map<?, ?> tip = tips.get(i);
            String command = Objects.toString(tip.get("command"), ""), hover = Objects.toString(tip.get("hover"), "");
            String name = Objects.toString(tip.get("name"), Objects.toString(tip.get("text"), "Tip"));
            Material icon = Material.matchMaterial(Objects.toString(tip.get("icon"), "COMPASS"));
            int slot = 10 + i + (i / 7) * 2;
            page.button(slot, Gui.icon(icon == null ? Material.COMPASS : icon, name, hover, command.isEmpty() ? "" : "<white>" + command, "<yellow>▸ Click to try it"), c -> {
                p.closeInventory();
                if (!command.isEmpty()) p.performCommand(CommandNames.resolve(command));
            });
        }
        page.button(31, Gui.back(), c -> plugin.hub.main(p));
        plugin.gui.show(p, page);
    }

    // ---- announcements, once a minute ----

    public void tickMinute() {
        if (plugin.enabled("announcements")) {
            int interval = config().getInt("announcements.interval-minutes", 0);
            List<String> messages = config().getStringList("announcements.messages");
            if (interval > 0 && !messages.isEmpty() && ++minutes >= interval) {
                minutes = 0;
                Bukkit.broadcast(Text.mini(config().getString("announcements.prefix", "") + messages.get(rotation++ % messages.size())));
            }
            List<Integer> marks = config().getIntegerList("announcements.event-reminders");
            plugin.events.upcoming().forEach((id, left) -> {
                if (marks.contains((int) (long) left) && !Objects.equals(reminded.get(id), left)) {
                    reminded.put(id, left);
                    Bukkit.broadcast(Text.msg(plugin, "event-reminder", "event", id, "minutes", left));
                }
            });
        }
        if (plugin.enabled("playtimerewards")) for (Player p : Bukkit.getOnlinePlayers()) claimDue(p);
    }

    // ---- playtime rewards ----

    private static int hoursPlayed(Player p) {
        return (int) (p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 72_000L);
    }

    private Set<String> claimed(Player p) {
        String raw = p.getPersistentDataContainer().get(claimedKey, PersistentDataType.STRING);
        return raw == null || raw.isEmpty() ? new HashSet<>() : new HashSet<>(Arrays.asList(raw.split(",")));
    }

    private List<String> milestones() {
        ConfigurationSection section = config().getConfigurationSection("playtime-rewards.milestones");
        if (section == null) return List.of();
        return section.getKeys(false).stream().sorted(Comparator.comparingInt(id -> section.getInt(id + ".hours"))).toList();
    }

    private void claimDue(Player p) {
        Set<String> done = claimed(p);
        long minutes = p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 1200L;
        // players who already had hours when this was switched on would otherwise be paid every milestone at once
        if (!p.getPersistentDataContainer().has(seededKey, PersistentDataType.BYTE)) {
            p.getPersistentDataContainer().set(seededKey, PersistentDataType.BYTE, (byte) 1);
            if (!config().getBoolean("playtime-rewards.pay-past-playtime", false)) {
                for (String id : milestones()) {
                    if (minutes >= config().getLong("playtime-rewards.milestones." + id + ".hours") * 60) done.add(id);
                }
                p.getPersistentDataContainer().set(claimedKey, PersistentDataType.STRING, String.join(",", done));
                return;
            }
        }
        for (String id : milestones()) {
            ConfigurationSection m = config().getConfigurationSection("playtime-rewards.milestones." + id);
            if (m == null || done.contains(id) || minutes < m.getLong("hours") * 60) continue;
            done.add(id);
            // marked before paying, so a reward is never given twice
            p.getPersistentDataContainer().set(claimedKey, PersistentDataType.STRING, String.join(",", done));
            double money = m.getDouble("money");
            if (money > 0 && plugin.hooks.hasEconomy()) plugin.hooks.deposit(p, money);
            for (String command : m.getStringList("commands")) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("{player}", p.getName()));
            }
            Text.send(plugin, p, "playtime-reward", "name", m.getString("name", id), "money", money);
        }
    }

    public void open(Player p) {
        if (!plugin.enabled("playtimerewards")) { Text.send(plugin, p, "module-disabled"); return; }
        Gui.Page page = plugin.gui.page("Playtime rewards", 4);
        Set<String> done = claimed(p);
        long minutes = p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 1200L;
        int index = 0;
        for (String id : milestones()) {
            ConfigurationSection m = config().getConfigurationSection("playtime-rewards.milestones." + id);
            if (m == null || index >= 14) continue;
            long goal = m.getLong("hours") * 60;
            boolean claimedAlready = done.contains(id);
            Material icon = Material.matchMaterial(m.getString("icon", "CLOCK"));
            List<String> lore = new ArrayList<>();
            lore.add("Needs <white>" + m.getLong("hours") + "h <gray>played");
            if (m.getDouble("money") > 0) lore.add("Reward <green>$" + Board.MONEY.format(m.getDouble("money")));
            if (!m.getStringList("commands").isEmpty()) lore.add("Plus an item reward");
            lore.add("");
            lore.add(claimedAlready ? "<green>✔ Claimed" : Gui.bar(minutes, goal));
            int slot = 10 + index + (index / 7) * 2;
            page.set(slot, Gui.icon(claimedAlready || icon == null ? (claimedAlready ? Material.LIME_DYE : Material.CLOCK) : icon,
                    (claimedAlready ? "<green>" : "<gold>") + m.getString("name", id), lore.toArray(String[]::new)));
            index++;
        }
        page.set(4, Gui.icon(Material.CLOCK, "<gold><bold>Time played", "<white>" + hoursPlayed(p) + "h <gray>on the server"));
        page.button(31, Gui.back(), c -> plugin.hub.main(p));
        plugin.gui.show(p, page);
    }

    // ---- objectives ----

    @EventHandler(ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() == PlayerFishEvent.State.CAUGHT_FISH && plugin.enabled("objectives")) plugin.quests.progress(e.getPlayer(), "FISH", 1);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onMobKill(EntityDeathEvent e) {
        Player killer = e.getEntity().getKiller();
        if (killer == null || e.getEntity() instanceof Player) return;
        if (plugin.enabled("objectives")) plugin.quests.progress(killer, "MOB", 1);
        plugin.contracts.onMobKill(killer, e.getEntityType());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        int fromX = e.getFrom().getBlockX() >> 4, fromZ = e.getFrom().getBlockZ() >> 4;
        int toX = e.getTo().getBlockX() >> 4, toZ = e.getTo().getBlockZ() >> 4;
        if (fromX == toX && fromZ == toZ || !plugin.enabled("objectives")) return;
        Player p = e.getPlayer();
        // pacing back and forth over the same few chunks counts once
        long key = ((long) toX << 32) ^ (toZ & 0xFFFFFFFFL) ^ ((long) e.getTo().getWorld().getName().hashCode() << 16);
        ArrayDeque<Long> recent = chunks.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
        if (recent.contains(key)) return;
        recent.addLast(key);
        if (recent.size() > RECENT_CHUNKS) recent.removeFirst();
        plugin.quests.progress(p, "EXPLORE", 1);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        chunks.remove(e.getPlayer().getUniqueId());
    }
}
