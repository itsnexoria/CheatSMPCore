package xyz.nexoria.cheatsmp.module.event;

import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.ItemStack;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

final class Airdrop extends GameEvent {
    private Block chest;
    private boolean looted;
    private int generation; // ignores chunk loads that finish after a stop

    Airdrop(CheatSMPPlugin plugin) {
        super(plugin, "airdrop", "airdrops");
    }

    /** The configured world, or the first overworld if that name does not exist on this server. */
    private World world() {
        String name = config().getString("world", "world");
        World world = Bukkit.getWorld(name);
        if (world != null) return world;
        for (World candidate : Bukkit.getWorlds()) {
            if (candidate.getEnvironment() == World.Environment.NORMAL) {
                plugin.getLogger().warning("airdrops.world '" + name + "' does not exist, using '" + candidate.getName() + "'. Set it in events.yml.");
                return candidate;
            }
        }
        return null;
    }

    @Override
    String problem() {
        return world() == null ? "no overworld was found; set airdrops.world in events.yml" : null;
    }

    @Override
    boolean begin() {
        World world = world();
        if (world == null) return false;
        looted = false;
        locate(world, ++generation, 10);
        return true;
    }

    private void locate(World world, int run, int attempts) {
        var c = config();
        var random = ThreadLocalRandom.current();
        double angle = random.nextDouble(Math.PI * 2);
        int min = c.getInt("min-radius"), max = Math.max(min + 1, c.getInt("max-radius"));
        double distance = random.nextInt(min, max);
        int x = c.getInt("center-x") + (int) (Math.cos(angle) * distance), z = c.getInt("center-z") + (int) (Math.sin(angle) * distance);
        world.getChunkAtAsync(x >> 4, z >> 4).thenAccept(chunk -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (!active || run != generation) return;
            Block ground = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (!ground.getType().isSolid() || ground.getY() >= world.getMaxHeight() - 1 || !world.getWorldBorder().isInside(ground.getLocation())
                    || !ground.getRelative(0, 1, 0).isEmpty()) {
                if (attempts > 1) locate(world, run, attempts - 1);
                else {
                    plugin.getLogger().warning("Airdrop: no safe spot found after 10 tries (is the area around center-x/center-z mostly ocean?)");
                    stop();
                }
                return;
            }
            place(ground.getRelative(0, 1, 0));
        }));
    }

    private void place(Block block) {
        chest = block;
        chest.getChunk().addPluginChunkTicket(plugin);
        chest.setType(Material.CHEST);
        if (chest.getState(false) instanceof Chest state) fill(state.getBlockInventory());
        Text.announce(plugin, "airdrop-start", "x", chest.getX(), "y", chest.getY(), "z", chest.getZ());
    }

    private void fill(org.bukkit.inventory.Inventory inventory) {
        record Loot(Material type, int min, int max, int weight) {}
        List<Loot> table = new ArrayList<>();
        for (String line : config().getStringList("loot")) {
            try {
                String[] p = line.split(":");
                Loot loot = new Loot(Objects.requireNonNull(Material.matchMaterial(p[0])), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
                if (loot.min < 1 || loot.max < loot.min || loot.weight < 1) throw new IllegalArgumentException();
                table.add(loot);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("Bad airdrop loot line: " + line);
            }
        }
        int total = table.stream().mapToInt(Loot::weight).sum();
        var random = ThreadLocalRandom.current();
        for (int i = 0; total > 0 && i < config().getInt("rolls"); i++) {
            int pick = random.nextInt(total);
            for (Loot l : table) {
                if ((pick -= l.weight) >= 0) continue;
                int amount = Math.min(random.nextInt(l.min, l.max + 1), l.type.getMaxStackSize());
                inventory.setItem(random.nextInt(inventory.getSize()), new ItemStack(l.type, amount));
                break;
            }
        }
    }

    @EventHandler
    public void onOpen(InventoryOpenEvent e) {
        if (chest == null || looted || !(e.getPlayer() instanceof Player p) || !(e.getInventory().getHolder(false) instanceof Chest c)
                || !c.getBlock().equals(chest)) return;
        looted = true;
        plugin.quests.progress(p, "AIRDROP", 1);
        Rewards.participation(plugin, p, config().getConfigurationSection("reward"));
        Text.announce(plugin, "airdrop-looted", "player", p.getName());
    }

    @Override
    void tick() {
        if (chest != null) chest.getWorld().spawnParticle(Particle.END_ROD, chest.getLocation().add(0.5, 6, 0.5), 20, 0.1, 5, 0.1, 0);
        if (seconds >= config().getInt("despawn-seconds") || (chest != null && chest.getType() != Material.CHEST)) stop();
    }

    @Override
    void cleanup() {
        generation++;
        if (chest == null) return;
        if (chest.getState(false) instanceof Chest state) {
            state.getBlockInventory().clear();
            chest.setType(Material.AIR);
        }
        chest.getChunk().removePluginChunkTicket(plugin);
        chest = null;
    }
}
