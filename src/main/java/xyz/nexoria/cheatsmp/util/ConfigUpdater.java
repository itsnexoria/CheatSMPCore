package xyz.nexoria.cheatsmp.util;

import org.bukkit.configuration.file.YamlConfiguration;

import java.util.List;
import java.util.Map;

/** Adds settings introduced by a new jar without touching the admin's values. */
public final class ConfigUpdater {
    private ConfigUpdater() {}

    // lists of entries admins remove from; only matters when there is no record of the previous defaults
    private static final Map<String, List<String>> EDITABLE = Map.of(
            "killstreaks", List.of("milestones"),
            "shop", List.of("items"),
            "kits", List.of("kits"),
            "pass", List.of("tiers"),
            "leaderboards", List.of("placeholders"),
            "quests", List.of("daily", "weekly", "season"),
            "features", List.of("playtime-rewards.milestones", "moderation.templates", "rewards.tiers"),
            "challenges", List.of("daily.pool", "weekly.pool"),
            "events", List.of("contest.types"),
            "achievements", List.of(""),
            "extras", List.of("limits.tile-entities-per-chunk"));

    /**
     * @param previous the defaults shipped by the last jar, or null if unknown. A key listed there
     *                 but missing from the admin's file was deleted on purpose and stays deleted.
     * @return number of settings added
     */
    public static int merge(String file, YamlConfiguration user, YamlConfiguration bundled, YamlConfiguration previous) {
        int added = 0;
        // decided up front, so adding the first entry of a section does not block its siblings
        List<String> protectedPaths = EDITABLE.getOrDefault(file, List.of()).stream()
                .filter(p -> p.isEmpty() ? !user.getKeys(false).isEmpty() : user.contains(p, true)).toList();
        for (String path : bundled.getKeys(true)) {
            if (bundled.isConfigurationSection(path) || user.contains(path, true) || blocked(user, path)) continue;
            if (previous != null ? previous.contains(path, true)
                    : protectedPaths.stream().anyMatch(p -> p.isEmpty() || path.startsWith(p + "."))) continue;
            user.set(path, bundled.get(path));
            for (int dot = path.length(); dot > 0; dot = path.lastIndexOf('.', dot - 1)) {
                String part = path.substring(0, dot);
                if (user.getComments(part).isEmpty()) user.setComments(part, bundled.getComments(part));
            }
            added++;
        }
        return added;
    }

    /** True if a parent of this path holds a plain value, which adding the key would destroy. */
    private static boolean blocked(YamlConfiguration user, String path) {
        for (int dot = path.indexOf('.'); dot > 0; dot = path.indexOf('.', dot + 1)) {
            String parent = path.substring(0, dot);
            if (user.contains(parent, true) && !user.isConfigurationSection(parent)) return true;
        }
        return false;
    }
}
