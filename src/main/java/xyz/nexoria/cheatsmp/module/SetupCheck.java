package xyz.nexoria.cheatsmp.module;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.ArrayList;
import java.util.List;

/** /csm setup: what still needs doing before every feature works. Problems are also logged at startup. */
public final class SetupCheck {
    public record Item(boolean ok, boolean required, String name, String fix) {}

    private final CheatSMPPlugin plugin;

    public SetupCheck(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean located(String path) {
        return Bukkit.getWorld(plugin.cfg("locations").getString(path + ".world", "")) != null;
    }

    public List<Item> items() {
        List<Item> out = new ArrayList<>();
        out.add(new Item(plugin.hooks.hasEconomy(), true, "Economy (Vault)",
                "Install Vault and an economy plugin such as EssentialsX. The shop, bounties, orders, rewards and more need money."));
        out.add(new Item(Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI"), false, "PlaceholderAPI",
                "Optional. Lets scoreboards and tab lists show %cheatsmp_...% values."));
        if (plugin.enabled("duels") || plugin.enabled("tournaments")) {
            out.add(new Item(plugin.duels.arenaReady(), true, "Duel arena",
                    "Stand at each spawn point and run /csm duel a and /csm duel b. Arena duels and tournaments need it."));
        }
        if (plugin.enabled("koth")) {
            out.add(new Item(located("koth"), true, "KOTH hill", "Stand on the hill and run /csm koth set <radius>."));
        }
        if (plugin.enabled("boss")) {
            out.add(new Item(located("boss"), true, "Boss spawn point", "Stand where it should spawn and run /csm boss set."));
        }
        if (plugin.enabled("airdrops")) {
            String world = plugin.cfg("events").getString("airdrops.world", "world");
            out.add(new Item(Bukkit.getWorld(world) != null, false, "Airdrop world '" + world + "'",
                    "That world does not exist, so the first overworld is used. Set airdrops.world in events.yml."));
        }
        return out;
    }

    public void send(CommandSender to) {
        to.sendMessage(Text.mini("<gold><bold>CheatSMP setup"));
        for (Item item : items()) {
            to.sendMessage(Text.mini((item.ok() ? "<green>\u2714 " : item.required() ? "<red>\u2718 " : "<yellow>! ") + "<white>" + item.name()));
            if (!item.ok()) to.sendMessage(Text.mini("<gray>   " + item.fix()));
        }
    }

    public void logProblems() {
        for (Item item : items()) {
            if (!item.ok() && item.required()) plugin.getLogger().warning("Setup: " + item.name() + " - " + item.fix());
        }
    }
}
