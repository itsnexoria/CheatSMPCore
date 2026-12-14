package xyz.nexoria.cheatsmp.module.event;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

final class BloodMoon extends GameEvent {
    private final BossBar bar = bar();

    BloodMoon(CheatSMPPlugin plugin) {
        super(plugin, "bloodmoon", "bloodmoon");
    }

    @Override
    boolean begin() {
        bar.name(Component.text("Blood Moon"));
        Text.announce(plugin, "bloodmoon-start", "bonus", config().getDouble("kill-bonus"));
        return true;
    }

    @Override
    void tick() {
        int duration = Math.max(1, config().getInt("duration-seconds", 600));
        bar.progress(clamp(1 - (double) seconds / duration));
        Bukkit.getOnlinePlayers().forEach(p -> p.showBossBar(bar));
        if (seconds >= duration) {
            Text.announce(plugin, "bloodmoon-end");
            stop();
        }
    }

    void reward(Player killer) {
        double bonus = config().getDouble("kill-bonus");
        if (bonus > 0 && plugin.hooks.hasEconomy()) plugin.hooks.deposit(killer, bonus);
    }

    @Override
    void cleanup() {
        hide(bar);
    }
}
