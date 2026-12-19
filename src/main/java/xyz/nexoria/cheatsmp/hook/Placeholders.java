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
        try {
            return request(player, params);
        } catch (RuntimeException e) {
            // scoreboards ask before every module has finished starting
            return "";
        }
    }

    private String request(OfflinePlayer player, String params) {
        if (player == null) return "";
        if (params.equals("bounty")) return Board.MONEY.format(plugin.bounties.total(player.getUniqueId()));
        java.util.UUID id = player.getUniqueId();
        switch (params) {
            case "team" -> {
                String team = plugin.teams.of(id);
                return team == null ? "" : team;
            }
            case "team_bank" -> {
                String team = plugin.teams.of(id);
                return team == null ? "0" : Board.MONEY.format(plugin.teamBank.balance(team));
            }
            case "season" -> {
                return String.valueOf(plugin.seasons.current());
            }
            case "combat_tag", "in_combat" -> {
                long left = player.getPlayer() == null ? 0 : plugin.combat.remaining(player.getPlayer());
                return params.equals("in_combat") ? String.valueOf(left > 0) : String.valueOf(left);
            }
            default -> { }
        }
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
            case "elo" -> String.valueOf(d.elo);
            case "assists" -> String.valueOf(d.assists);
            case "best_streak" -> String.valueOf(d.bestStreak);
            case "raids" -> String.valueOf(d.raids);
            case "bounties_claimed" -> String.valueOf(d.bountiesClaimed);
            case "blocks_mined" -> String.valueOf(d.blocksMined);
            case "playtime_hours" -> String.valueOf((player.getPlayer() == null ? d.playtime
                    : player.getPlayer().getStatistic(org.bukkit.Statistic.PLAY_ONE_MINUTE) / 20L) / 3600);
            default -> null;
        };
    }
}
