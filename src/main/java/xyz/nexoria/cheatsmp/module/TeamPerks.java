package xyz.nexoria.cheatsmp.module;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;
import java.util.concurrent.TimeUnit;

/** Team XP, levels and the vault. Each team has exactly one live vault inventory, shared by all viewers. */
public final class TeamPerks implements Listener {
    private static final class Info {
        long xp;
        String stored = "", written = "";
        long writtenXp;
        Vault vault;
    }
    private static final class Vault implements InventoryHolder {
        String team;
        Inventory inventory;
        @Override public @NotNull Inventory getInventory() { return inventory; }
    }

    private final CheatSMPPlugin plugin;
    private final Map<String, Info> teams = new HashMap<>();

    public TeamPerks(CheatSMPPlugin plugin) throws Exception {
        this.plugin = plugin;
        plugin.db.call(c -> Database.query(c, "SELECT name, xp, vault FROM team_data", r -> {
            Info i = new Info();
            i.xp = i.writtenXp = r.getLong(2);
            i.stored = i.written = r.getString(3);
            return Map.entry(r.getString(1), i);
        })).get(10, TimeUnit.SECONDS).forEach(e -> teams.put(e.getKey(), e.getValue()));
    }

    private static int level(long xp) {
        return (int) Math.min(20, 1 + Math.sqrt(xp / 500.0));
    }

    private static String encode(Inventory inv) {
        return Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(inv.getContents()));
    }

    public void progress(Player p, String type, int amount) {
        String team = plugin.teams.of(p.getUniqueId());
        if (team == null || !plugin.enabled("teams")) return;
        Info i = teams.computeIfAbsent(team, t -> new Info());
        int before = level(i.xp);
        i.xp += plugin.cfg("social").getLong("team.xp." + type) * amount;
        if (level(i.xp) > before) Text.broadcast(plugin, "team-levelup", "name", team, "level", level(i.xp));
    }

    public void open(Player p, String team) {
        if (!plugin.enabled("teamvault") || plugin.combat.tagged(p)) { Text.send(plugin, p, "busy"); return; }
        Info i = teams.computeIfAbsent(team, t -> new Info());
        int size = 9 * Math.min(6, level(i.xp));
        if (i.vault == null || (i.vault.inventory.getSize() < size && i.vault.inventory.getViewers().isEmpty())) {
            ItemStack[] old = i.vault != null ? i.vault.inventory.getContents()
                    : i.stored.isEmpty() ? new ItemStack[0] : ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(i.stored));
            Vault v = new Vault();
            v.team = team;
            v.inventory = Bukkit.createInventory(v, Math.max(size, old.length), Component.text("Team vault: " + team));
            v.inventory.setContents(old);
            i.vault = v;
        }
        p.openInventory(i.vault.inventory);
    }

    /** Writes anything that changed. */
    public void flush() {
        teams.forEach((name, i) -> {
            String now = i.vault == null ? i.stored : encode(i.vault.inventory);
            if (now.equals(i.written) && i.xp == i.writtenXp) return;
            i.stored = i.written = now;
            i.writtenXp = i.xp;
            plugin.db.update("REPLACE INTO team_data (name,xp,vault) VALUES (?,?,?)", name, i.xp, now);
        });
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder(false) instanceof Vault)) return;
        // after the event, so the cursor stack has settled
        Bukkit.getScheduler().runTask(plugin, () -> {
            flush();
            ((Player) e.getPlayer()).saveData();
        });
    }

    public void closeViewers(Player p) {
        if (p != null && p.getOpenInventory().getTopInventory().getHolder(false) instanceof Vault) p.closeInventory();
    }

    public void closeAll() {
        Bukkit.getOnlinePlayers().forEach(this::closeViewers);
        flush();
    }

    /** A team may only disband with an empty vault. */
    public boolean remove(String team) {
        Info i = teams.get(team);
        if (i != null) {
            boolean empty = i.vault != null ? i.vault.inventory.isEmpty() : i.stored.isEmpty()
                    || Arrays.stream(ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(i.stored))).allMatch(s -> s == null || s.isEmpty());
            if (!empty) return false;
            if (i.vault != null) List.copyOf(i.vault.inventory.getViewers()).forEach(v -> v.closeInventory());
        }
        teams.remove(team);
        plugin.db.update("DELETE FROM team_data WHERE name = ?", team);
        return true;
    }

    public void show(Player p, String team) {
        long xp = teams.containsKey(team) ? teams.get(team).xp : 0;
        Text.send(plugin, p, "team-level", "name", team, "level", level(xp), "xp", xp);
    }

    public void top(Player p) {
        teams.entrySet().stream().sorted(Comparator.comparingLong((Map.Entry<String, Info> e) -> e.getValue().xp).reversed()).limit(10)
                .forEach(e -> Text.send(plugin, p, "team-level", "name", e.getKey(), "level", level(e.getValue().xp), "xp", e.getValue().xp));
    }
}
