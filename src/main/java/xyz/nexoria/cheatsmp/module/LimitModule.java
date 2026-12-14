package xyz.nexoria.cheatsmp.module;

import org.bukkit.Chunk;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;

public final class LimitModule implements Listener {
    private record Key(UUID world, long chunk) {}
    private final CheatSMPPlugin plugin;
    private final Map<Key, Integer> redstone = new HashMap<>(); // cleared every second

    public LimitModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    public void tick() {
        redstone.clear();
    }

    private boolean overActivity(org.bukkit.block.Block b) {
        int max = plugin.cfg("extras").getInt("limits.redstone-updates-per-chunk-per-second");
        if (!plugin.enabled("limits") || max <= 0) return false;
        return redstone.merge(new Key(b.getWorld().getUID(), Chunk.getChunkKey(b.getX() >> 4, b.getZ() >> 4)), 1, Integer::sum) > max;
    }

    @EventHandler
    public void onRedstone(BlockRedstoneEvent e) {
        if (overActivity(e.getBlock())) e.setNewCurrent(e.getOldCurrent());
    }

    @EventHandler(ignoreCancelled = true)
    public void onExtend(BlockPistonExtendEvent e) {
        if (overActivity(e.getBlock())) e.setCancelled(true);
    }

    private boolean crowded(Chunk chunk) {
        int max = plugin.cfg("extras").getInt("limits.entities-per-chunk");
        if (!plugin.enabled("limits") || max <= 0) return false;
        return Arrays.stream(chunk.getEntities()).filter(e -> !(e instanceof Player) && !(e instanceof org.bukkit.entity.Item)).count() >= max;
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        // plugin spawns (bosses, NPCs) are exempt
        if (e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.CUSTOM && crowded(e.getLocation().getChunk())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent e) {
        Entity entity = e.getEntity();
        if (crowded(entity.getLocation().getChunk())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        int max = plugin.cfg("extras").getInt("limits.tile-entities-per-chunk." + e.getBlockPlaced().getType().name());
        if (!plugin.enabled("limits") || max <= 0) return;
        var type = e.getBlockPlaced().getType();
        // count includes the block just placed; scanned from a snapshot because pistons are not block entities
        var snapshot = e.getBlockPlaced().getChunk().getChunkSnapshot();
        int count = 0;
        for (int y = e.getBlock().getWorld().getMinHeight(); y < e.getBlock().getWorld().getMaxHeight(); y++)
            for (int x = 0; x < 16; x++)
                for (int z = 0; z < 16; z++)
                    if (snapshot.getBlockType(x, y, z) == type) count++;
        if (count > max) {
            e.setCancelled(true);
            Text.send(plugin, e.getPlayer(), "limit");
        }
    }
}
