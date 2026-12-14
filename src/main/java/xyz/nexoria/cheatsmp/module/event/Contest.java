package xyz.nexoria.cheatsmp.module.event;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Most blocks mined or players killed wins. */
final class Contest extends GameEvent {
    private final BossBar bar = bar();
    private final Map<UUID, Integer> scores = new HashMap<>();
    private String type;

    Contest(CheatSMPPlugin plugin) {
        super(plugin, "contest", "contest");
    }

    @Override
    boolean begin() {
        type = ThreadLocalRandom.current().nextInt(4) == 0 ? "KILL" : "MINE";
        scores.clear();
        bar.name(Component.text(type + " contest"));
        Text.announce(plugin, "contest-start", "type", type, "minutes", config().getInt("duration-seconds", 600) / 60);
        return true;
    }

    void score(Player p, String kind, int amount) {
        if (active && kind.equals(type)) scores.merge(p.getUniqueId(), amount, Integer::sum);
    }

    @Override
    void tick() {
        int duration = Math.max(1, config().getInt("duration-seconds", 600));
        bar.progress(clamp(1 - (double) seconds / duration));
        Bukkit.getOnlinePlayers().forEach(p -> p.showBossBar(bar));
        if (seconds < duration) return;
        List<Double> rewards = config().getDoubleList("rewards");
        var ranking = scores.entrySet().stream().sorted(Map.Entry.<UUID, Integer>comparingByValue().reversed()).limit(rewards.size()).toList();
        Text.announce(plugin, "contest-end");
        for (int i = 0; i < ranking.size(); i++) {
            var winner = Bukkit.getOfflinePlayer(ranking.get(i).getKey());
            if (plugin.hooks.hasEconomy()) plugin.hooks.deposit(winner, rewards.get(i));
            Text.broadcast(plugin, "contest-win", "rank", i + 1, "player", winner.getName(), "score", ranking.get(i).getValue());
        }
        stop();
    }

    @Override
    void cleanup() {
        hide(bar);
    }
}
