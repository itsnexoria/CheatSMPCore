package xyz.nexoria.cheatsmp.module;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Scoreboard;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Floating damage numbers (only the attacker sees them) and hearts below names. */
public final class IndicatorModule implements Listener {
    private static final String OBJECTIVE = "csm_hp";
    private final CheatSMPPlugin plugin;

    public IndicatorModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!plugin.enabled("indicators") || !(e.getEntity() instanceof LivingEntity victim)
                || !(e.getDamageSource().getCausingEntity() instanceof Player attacker) || attacker.equals(victim) || e.getFinalDamage() <= 0) return;
        var random = ThreadLocalRandom.current();
        var at = victim.getLocation().add(random.nextDouble(-0.5, 0.5), victim.getHeight(), random.nextDouble(-0.5, 0.5));
        TextDisplay text = victim.getWorld().spawn(at, TextDisplay.class, d -> {
            d.setPersistent(false);
            d.setVisibleByDefault(false);
            d.setBillboard(Display.Billboard.CENTER);
            d.text(Component.text(String.format(Locale.US, "-%.1f", e.getFinalDamage()), NamedTextColor.RED));
        });
        attacker.showEntity(plugin, text);
        Bukkit.getScheduler().runTaskLater(plugin, text::remove, 20L);
    }

    /** Runs every second on every scoreboard a player is currently viewing. */
    public void tick() {
        Set<Scoreboard> boards = new HashSet<>();
        Bukkit.getOnlinePlayers().forEach(p -> boards.add(p.getScoreboard()));
        for (Scoreboard board : boards) {
            var objective = board.getObjective(OBJECTIVE);
            if (!plugin.enabled("healthnames")) {
                if (objective != null) objective.unregister();
                continue;
            }
            if (objective == null) {
                objective = board.registerNewObjective(OBJECTIVE, Criteria.DUMMY, Component.text("\u2764", NamedTextColor.RED));
                objective.setDisplaySlot(DisplaySlot.BELOW_NAME);
            }
            for (Player target : Bukkit.getOnlinePlayers()) {
                objective.getScore(target.getName()).setScore((int) Math.ceil(target.getHealth()));
            }
        }
    }

    public void stopAll() {
        var objective = Bukkit.getScoreboardManager().getMainScoreboard().getObjective(OBJECTIVE);
        if (objective != null) objective.unregister();
    }
}
