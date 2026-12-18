package xyz.nexoria.cheatsmp.module;

import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.module.event.Rewards;
import xyz.nexoria.cheatsmp.util.Text;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.IsoFields;

/** Progress lives on the player as "period:progress". Periods reset at 00:00 UTC. */
public final class QuestModule {
    private static final String[] PERIODS = {"daily", "weekly", "season"};
    private final CheatSMPPlugin plugin;

    public QuestModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private String stamp(String period) {
        if (period.equals("season")) return "S" + (plugin.seasons == null ? 0 : plugin.seasons.current());
        LocalDate now = LocalDate.now(ZoneOffset.UTC);
        return period.equals("daily") ? now.toString()
                : now.get(IsoFields.WEEK_BASED_YEAR) + "W" + now.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
    }

    private NamespacedKey key(String period, String id) {
        return new NamespacedKey(plugin, "quest_" + period + "_" + id);
    }

    private int current(Player p, String period, String id) {
        String raw = p.getPersistentDataContainer().get(key(period, id), PersistentDataType.STRING);
        if (raw == null || !raw.startsWith(stamp(period) + ":")) return 0;
        return Integer.parseInt(raw.substring(raw.indexOf(':') + 1));
    }

    public void progress(Player p, String type, int amount) {
        plugin.events.score(p, type, amount);
        if (plugin.challenges != null) plugin.challenges.progress(p, type, amount);
        plugin.teamPerks.progress(p, type, amount);
        if (!plugin.enabled("quests")) return;
        for (String period : PERIODS) {
            ConfigurationSection quests = plugin.cfg("quests").getConfigurationSection(period);
            if (quests == null) continue;
            for (String id : quests.getKeys(false)) {
                ConfigurationSection q = quests.getConfigurationSection(id);
                if (q == null || !type.equalsIgnoreCase(q.getString("type"))) continue;
                int goal = q.getInt("amount"), before = current(p, period, id);
                if (before >= goal) continue;
                int after = Math.min(goal, before + amount);
                p.getPersistentDataContainer().set(key(period, id), PersistentDataType.STRING, stamp(period) + ":" + after);
                if (after < goal) continue;
                double money = q.getDouble("money");
                Rewards.give(plugin, p, q);
                Text.send(plugin, p, "quest-done", "name", q.getString("name", id), "money", money);
                plugin.pass.add(p, q.getLong("xp", plugin.cfg("pass").getLong(period + "-quest-xp")));
            }
        }
    }

    public record View(String period, String name, int progress, int goal, double money) {}

    public java.util.List<View> views(Player p) {
        java.util.List<View> out = new java.util.ArrayList<>();
        for (String period : PERIODS) {
            ConfigurationSection quests = plugin.cfg("quests").getConfigurationSection(period);
            if (quests == null) continue;
            for (String id : quests.getKeys(false)) {
                out.add(new View(period, quests.getString(id + ".name", id), current(p, period, id), quests.getInt(id + ".amount"), quests.getDouble(id + ".money")));
            }
        }
        return out;
    }

    public void show(Player p) {
        for (String period : PERIODS) {
            ConfigurationSection quests = plugin.cfg("quests").getConfigurationSection(period);
            if (quests == null) continue;
            for (String id : quests.getKeys(false)) {
                p.sendMessage(Text.msg(plugin, "quest-line", "period", period, "name", quests.getString(id + ".name", id),
                        "progress", current(p, period, id), "amount", quests.getInt(id + ".amount")));
            }
        }
    }
}
