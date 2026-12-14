package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.io.File;
import java.io.IOException;
import java.util.*;

/**
 * Kits and spectating. A real inventory is written to disk before it is swapped out, and restoring
 * replaces the whole inventory, so a crash can neither lose nor duplicate items.
 */
public final class DuelExtras implements Listener {
    private final CheatSMPPlugin plugin;
    private final File file;
    private final YamlConfiguration saved;
    private final Map<UUID, UUID> watching = new HashMap<>(); // spectator -> duellist
    private boolean moving;

    public DuelExtras(CheatSMPPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "duel-inventories.yml");
        this.saved = YamlConfiguration.loadConfiguration(file);
    }

    public List<String> kits() {
        var s = plugin.cfg("kits").getConfigurationSection("kits");
        return s == null || !plugin.enabled("duelkits") ? List.of() : s.getKeys(false).stream().filter(k -> k.matches("[a-z0-9_]+")).toList();
    }

    public boolean usingKit(Player p) {
        return saved.contains(p.getUniqueId().toString());
    }

    private boolean persist() {
        try {
            saved.save(file);
            return true;
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save duel-inventories.yml: " + e.getMessage());
            return false;
        }
    }

    private static ItemStack item(String raw) {
        String[] p = raw.split(":");
        Material m = Material.matchMaterial(p[0]);
        if (m == null || !m.isItem()) return null;
        try { return new ItemStack(m, p.length > 1 ? Integer.parseInt(p[1]) : 1); }
        catch (IllegalArgumentException e) { return null; }
    }

    /** Returns false (nothing changed) if the real inventory could not be stored. */
    public boolean equip(Player p, String kit) {
        p.closeInventory(); // returns cursor and crafting items first
        String id = p.getUniqueId().toString();
        saved.set(id, Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(p.getInventory().getContents())));
        if (!persist()) {
            saved.set(id, null);
            return false;
        }
        var inv = p.getInventory();
        inv.clear();
        ItemStack[] kitItems = contents(kit);
        int[] layout = layout(p, kit);
        ItemStack[] out = kitItems.clone();
        for (int i = 0; i < 36; i++) out[i] = kitItems[layout[i]];
        inv.setContents(out);
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
        return true;
    }

    /** Full player-inventory layout of a kit (storage 0-35, armour 36-39, offhand 40). */
    public ItemStack[] contents(String kit) {
        var cfg = plugin.cfg("kits");
        String base = "kits." + kit + ".";
        ItemStack[] out = new ItemStack[41];
        String data = cfg.getString(base + "data");
        if (data != null) { // saved in game with /csm kit save
            ItemStack[] stored = ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(data));
            for (int i = 0; i < Math.min(out.length, stored.length); i++) out[i] = stored[i] == null || stored[i].isEmpty() ? null : stored[i];
            return out;
        }
        List<String> armor = cfg.getStringList(base + "armor"); // helmet first
        if (armor.size() == 4) for (int n = 0; n < 4; n++) out[39 - n] = item(armor.get(n));
        int slot = 0;
        for (String raw : cfg.getStringList(base + "items")) {
            ItemStack stack = item(raw);
            if (stack != null && slot < 36) out[slot++] = stack;
        }
        ItemStack offhand = item(cfg.getString(base + "offhand", "AIR"));
        out[40] = offhand == null || offhand.getType().isAir() ? null : offhand;
        return out;
    }

    /** The player's slot arrangement, or the identity if none or invalid. */
    public int[] layout(Player p, String kit) {
        int[] out = new int[36];
        String raw = p.getPersistentDataContainer().get(new NamespacedKey(plugin, "layout_" + kit), PersistentDataType.STRING);
        String[] parts = raw == null ? new String[0] : raw.split(",");
        boolean[] seen = new boolean[36];
        boolean valid = parts.length == 36;
        for (int i = 0; valid && i < 36; i++) {
            out[i] = Integer.parseInt(parts[i]);
            // must be a permutation, or an item could be handed out twice
            valid = out[i] >= 0 && out[i] < 36 && !seen[out[i]];
            if (valid) seen[out[i]] = true;
        }
        if (!valid) for (int i = 0; i < 36; i++) out[i] = i;
        return out;
    }

    public void saveLayout(Player p, String kit, int[] layout) {
        p.getPersistentDataContainer().set(new NamespacedKey(plugin, "layout_" + kit), PersistentDataType.STRING,
                String.join(",", Arrays.stream(layout).mapToObj(String::valueOf).toList()));
    }

    public void restore(Player p) {
        String id = p.getUniqueId().toString(), data = saved.getString(id);
        if (data == null) return;
        p.closeInventory();
        p.getInventory().setContents(ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(data)));
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
        p.saveData();
        saved.set(id, null);
        persist();
    }

    // ---- spectating ----

    private NamespacedKey key() {
        return new NamespacedKey(plugin, "spectating");
    }

    public void watch(Player p, Player duellist) {
        // arena only, otherwise spectator mode can be used to scout bases
        if (!plugin.enabled("spectate") || !plugin.duels.inArena(duellist) || !plugin.duels.inDuel(duellist) || plugin.duels.inDuel(p) || watching.containsKey(p.getUniqueId())
                || plugin.combat.tagged(p) || plugin.staff.frozen(p) || p.getGameMode() != GameMode.SURVIVAL || p.isDead()) {
            Text.send(plugin, p, "busy");
            return;
        }
        Location l = p.getLocation();
        // stored on the player so a restart still returns them
        p.getPersistentDataContainer().set(key(), PersistentDataType.STRING,
                l.getWorld().getName() + ";" + l.getX() + ";" + l.getY() + ";" + l.getZ());
        watching.put(p.getUniqueId(), duellist.getUniqueId());
        p.setGameMode(GameMode.SPECTATOR);
        jump(p, duellist.getLocation().add(0, 3, 0));
        Text.send(plugin, p, "watching");
    }

    private void jump(Player p, Location to) {
        moving = true;
        p.teleport(to);
        moving = false;
    }

    public void leave(Player p) {
        watching.remove(p.getUniqueId());
        String raw = p.getPersistentDataContainer().get(key(), PersistentDataType.STRING);
        if (raw == null) return;
        String[] s = raw.split(";");
        var world = Bukkit.getWorld(s[0]);
        jump(p, world == null ? Bukkit.getWorlds().get(0).getSpawnLocation()
                : new Location(world, Double.parseDouble(s[1]), Double.parseDouble(s[2]), Double.parseDouble(s[3])));
        p.setGameMode(GameMode.SURVIVAL);
        p.getPersistentDataContainer().remove(key());
    }

    /** Ends spectating when the duel does, and keeps spectators near the fight. */
    public void tick() {
        for (var entry : List.copyOf(watching.entrySet())) {
            Player p = Bukkit.getPlayer(entry.getKey()), d = Bukkit.getPlayer(entry.getValue());
            if (p == null) { watching.remove(entry.getKey()); continue; }
            if (d == null || !plugin.duels.inDuel(d)) leave(p);
            else if (!p.getWorld().equals(d.getWorld()) || p.getLocation().distanceSquared(d.getLocation()) > 40 * 40) {
                p.setSpectatorTarget(null);
                jump(p, d.getLocation().add(0, 3, 0));
            }
        }
    }

    public void stopAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            leave(p);
            restore(p);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent e) {
        restore(e.getPlayer());
        leave(e.getPlayer());
    }

    // after DuelModule (LOWEST) has ended the duel
    @EventHandler(priority = EventPriority.LOW)
    public void onQuit(PlayerQuitEvent e) {
        leave(e.getPlayer());
        restore(e.getPlayer());
    }

    private void block(Player p, Cancellable e) {
        if (usingKit(p) || watching.containsKey(p.getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        // blocks only: eating, bows and shields must still work
        if (e.getClickedBlock() != null && (usingKit(e.getPlayer()) || watching.containsKey(e.getPlayer().getUniqueId()))) {
            e.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        block(e.getPlayer(), e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntity(PlayerInteractEntityEvent e) {
        block(e.getPlayer(), e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onStand(PlayerArmorStandManipulateEvent e) {
        block(e.getPlayer(), e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        block(e.getPlayer(), e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        block(e.getPlayer(), e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        block(e.getPlayer(), e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p) block(p, e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent e) {
        if (e.getPlayer() instanceof Player p) block(p, e);
    }

    @EventHandler(ignoreCancelled = true)
    public void onShoot(ProjectileLaunchEvent e) {
        if (e.getEntity() instanceof AbstractArrow arrow && arrow.getShooter() instanceof Player p && usingKit(p)) {
            arrow.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        if (!moving && watching.containsKey(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    private boolean leaving(String message) {
        String[] parts = message.substring(1).trim().toLowerCase(Locale.ROOT).split(" ");
        return parts.length == 2 && parts[1].equals("leave") && Bukkit.getCommandMap().getCommand(parts[0]) == plugin.getCommand("duel");
    }

    @EventHandler(ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (watching.containsKey(e.getPlayer().getUniqueId()) && !leaving(e.getMessage())) {
            e.setCancelled(true);
            Text.send(plugin, e.getPlayer(), "watching");
        }
    }
}
