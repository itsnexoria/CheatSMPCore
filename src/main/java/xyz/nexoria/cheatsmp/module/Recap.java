package xyz.nexoria.cheatsmp.module;

import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.command.CommandNames;
import xyz.nexoria.cheatsmp.gui.Gui;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

/** Remembers the last few hits a player took, so after dying they can see what happened. */
public final class Recap implements Listener {
    private record Hit(long at, double damage, String cause, String attacker, String weapon) {}
    private record Death(long at, String message, List<Hit> hits) {}

    private static final int KEEP = 12;

    private final CheatSMPPlugin plugin;
    private final Map<UUID, ArrayDeque<Hit>> hits = new HashMap<>();
    private final Map<UUID, Death> deaths = new HashMap<>();

    public Recap(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private long window() {
        return Math.max(5, plugin.cfg("features").getLong("recap.seconds", 15)) * 1000;
    }

    private static String pretty(String text) {
        String lower = text.toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player victim) || !plugin.enabled("recap") || e.getFinalDamage() <= 0) return;
        String attacker = "", weapon = "";
        if (e instanceof EntityDamageByEntityEvent byEntity) {
            Entity source = byEntity.getDamager();
            if (source instanceof Projectile projectile && projectile.getShooter() instanceof Entity shooter) source = shooter;
            attacker = source.getName();
            if (source instanceof LivingEntity living && living.getEquipment() != null) {
                ItemStack held = living.getEquipment().getItemInMainHand();
                if (held.getType() != Material.AIR) weapon = pretty(held.getType().name());
            }
        }
        long now = System.currentTimeMillis();
        ArrayDeque<Hit> recent = hits.computeIfAbsent(victim.getUniqueId(), k -> new ArrayDeque<>());
        recent.addLast(new Hit(now, e.getFinalDamage(), pretty(e.getCause().name()), attacker, weapon));
        while (recent.size() > KEEP || (!recent.isEmpty() && now - recent.peekFirst().at() > window())) recent.removeFirst();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        if (!plugin.enabled("recap")) return;
        ArrayDeque<Hit> recent = hits.remove(p.getUniqueId());
        if (recent == null || recent.isEmpty()) return;
        long now = System.currentTimeMillis();
        List<Hit> list = recent.stream().filter(h -> now - h.at() <= window()).toList();
        String message = e.deathMessage() == null ? "" : PlainTextComponentSerializer.plainText().serialize(e.deathMessage());
        deaths.put(p.getUniqueId(), new Death(now, message, list));
        p.sendMessage(Text.mini("<gray>You died. <yellow>▸ Click for your death recap").clickEvent(ClickEvent.runCommand("/" + CommandNames.resolve("recap"))));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        hits.remove(e.getPlayer().getUniqueId());
        deaths.remove(e.getPlayer().getUniqueId());
    }

    public void open(Player p) {
        if (!plugin.enabled("recap")) { Text.send(plugin, p, "module-disabled"); return; }
        Death death = deaths.get(p.getUniqueId());
        if (death == null) { Text.send(plugin, p, "recap-none"); return; }
        Gui.Page page = plugin.gui.page("Death recap", 4);
        double total = death.hits().stream().mapToDouble(Hit::damage).sum();
        page.set(4, Gui.icon(Material.SKELETON_SKULL, "<red><bold>Your last fight",
                death.message().isEmpty() ? "You died" : death.message(), "Damage taken <white>" + String.format(Locale.US, "%.1f", total / 2) + " hearts",
                "Hits <white>" + death.hits().size()));
        for (int i = 0; i < Math.min(14, death.hits().size()); i++) {
            Hit h = death.hits().get(i);
            List<String> lore = new ArrayList<>();
            if (!h.attacker().isEmpty()) lore.add("From <white>" + h.attacker());
            if (!h.weapon().isEmpty()) lore.add("With <white>" + h.weapon());
            lore.add("Cause <white>" + h.cause());
            lore.add("<dark_gray>" + String.format(Locale.US, "%.1f", (death.at() - h.at()) / 1000.0) + "s before you died");
            page.set(10 + i + (i / 7) * 2, Gui.icon(h.attacker().isEmpty() ? Material.PAPER : Material.IRON_SWORD,
                    "<red>-" + String.format(Locale.US, "%.1f", h.damage() / 2) + " hearts", lore.toArray(String[]::new)));
        }
        page.button(31, Gui.back(), c -> plugin.hub.main(p));
        plugin.gui.show(p, page);
    }
}
