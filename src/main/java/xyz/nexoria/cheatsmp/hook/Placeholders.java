package xyz.nexoria.cheatsmp.hook;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.PlayerData;
import xyz.nexoria.cheatsmp.module.Board;

/** Online players only: offline values would need blocking queries. */
final class Placeholders extends PlaceholderExpansion {
    private final CheatSMPPlugin plugin;

    Placeholders(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    @Override public @NotNull String getIdentifier() { return "cheatsmp"; }
    @Override public @NotNull String getAuthor() { return "Nexoria Network"; }
    @Override public @NotNull String getVersion() { return "1.0.0"; }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
        if (player == null) return "";
        if (params.equals("bounty")) return Board.MONEY.format(plugin.bounties.total(player.getUniqueId()));
        PlayerData d = plugin.data.get(player.getUniqueId());
        if (d == null) return "";
        return switch (params) {
            case "kills" -> String.valueOf(d.kills);
            case "deaths" -> String.valueOf(d.deaths);
            case "kdr" -> Board.KDR.format(d.kdr());
            case "streak" -> String.valueOf(d.streak);
            case "balance" -> Board.MONEY.format(plugin.hooks.hasEconomy() ? plugin.hooks.balance(player) : d.money);
            case "playtime" -> Board.PLAYTIME.format(player.getPlayer() == null ? d.playtime
                    : player.getPlayer().getStatistic(org.bukkit.Statistic.PLAY_ONE_MINUTE) / 20.0);
            case "title" -> (player.getPlayer() == null ? ""
                    : net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection().serialize(
                            xyz.nexoria.cheatsmp.util.Text.mini(plugin.achievements.title(player.getPlayer()))));
            case "reputation" -> Board.title(plugin, d);
            default -> null;
        };
    }
}
