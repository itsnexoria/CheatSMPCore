package xyz.nexoria.cheatsmp.module.event;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;

public final class Rewards {
    private Rewards() {}

    public static void give(CheatSMPPlugin plugin, Player player, ConfigurationSection reward) {
        if (reward == null) return;
        double money = reward.getDouble("money");
        if (money > 0 && plugin.hooks.hasEconomy()) plugin.hooks.deposit(player, money);
        for (String command : reward.getStringList("commands")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("{player}", player.getName()));
        }
    }

    /** A reward for taking part in an event: also counts toward EVENT quests and challenges. */
    public static void participation(CheatSMPPlugin plugin, Player player, ConfigurationSection reward) {
        give(plugin, player, reward);
        if (plugin.enabled("objectives")) plugin.quests.progress(player, "EVENT", 1);
    }
}
