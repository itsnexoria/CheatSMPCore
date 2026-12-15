package xyz.nexoria.cheatsmp.hook;

import me.clip.placeholderapi.PlaceholderAPI;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** Only touches PlaceholderAPI classes when the plugin is present. */
public final class Papi {
    private Papi() {}

    /** The resolved text, or null if PlaceholderAPI or the expansion is missing. Main thread. */
    public static String resolve(Player p, String placeholder) {
        if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) return null;
        String value = PlaceholderAPI.setPlaceholders(p, placeholder);
        return value.isBlank() || value.equals(placeholder) ? null : value.replaceAll("[§&][0-9a-fk-orA-FK-OR]", "");
    }
}
