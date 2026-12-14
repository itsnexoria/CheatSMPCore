package xyz.nexoria.cheatsmp.util;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;

public final class Text {
    private Text() {}

    /** pairs: key, value, key, value... Values are inserted as plain text (no tag injection). */
    public static Component mini(String template, Object... pairs) {
        TagResolver.Builder resolver = TagResolver.builder();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            resolver.resolver(Placeholder.unparsed(pairs[i].toString(), String.valueOf(pairs[i + 1])));
        }
        return MiniMessage.miniMessage().deserialize(template, resolver.build());
    }

    public static Component msg(CheatSMPPlugin plugin, String key, Object... pairs) {
        return mini(plugin.cfg("messages").getString(key, key), pairs);
    }

    public static void send(CheatSMPPlugin plugin, CommandSender to, String key, Object... pairs) {
        to.sendMessage(mini(plugin.cfg("messages").getString("prefix", "") + plugin.cfg("messages").getString(key, key), pairs));
    }

    public static void broadcast(CheatSMPPlugin plugin, String key, Object... pairs) {
        Component message = mini(plugin.cfg("messages").getString("prefix", "") + plugin.cfg("messages").getString(key, key), pairs);
        Bukkit.broadcast(message);
        if (plugin.hooks != null) plugin.hooks.discord(message);
    }

    public static void sound(CheatSMPPlugin plugin, Player p, String key) {
        String name = plugin.cfg("messages").getString("sounds." + key, "");
        if (!name.isEmpty() && Key.parseable(name)) p.playSound(Sound.sound(Key.key(name), Sound.Source.MASTER, 1f, 1f));
    }

    public static void title(CheatSMPPlugin plugin, Player p, String key, Object... pairs) {
        p.showTitle(Title.title(msg(plugin, key, pairs), Component.empty()));
    }

    /** Broadcast plus the event sound. */
    public static void announce(CheatSMPPlugin plugin, String key, Object... pairs) {
        broadcast(plugin, key, pairs);
        Bukkit.getOnlinePlayers().forEach(p -> sound(plugin, p, "event"));
    }

    public static String duration(long seconds) {
        return (seconds / 86400) + "d " + (seconds % 86400 / 3600) + "h " + (seconds % 3600 / 60) + "m";
    }
}
