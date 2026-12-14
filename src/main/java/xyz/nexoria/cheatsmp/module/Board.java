package xyz.nexoria.cheatsmp.module;

import org.bukkit.Material;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.PlayerData;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.Locale;

/** Leaderboard and reputation types. */
public enum Board {
    KILLS(Material.IRON_SWORD), DEATHS(Material.SKELETON_SKULL), KDR(Material.BOW), STREAK(Material.BLAZE_POWDER),
    BESTSTREAK(Material.BLAZE_ROD), MINED(Material.IRON_PICKAXE), PLAYTIME(Material.CLOCK), MONEY(Material.EMERALD), RAIDS(Material.TNT), ASSISTS(Material.SHIELD), ELO(Material.NETHERITE_SWORD),
    HUNTER(Material.CROSSBOW), RAIDER(Material.FLINT_AND_STEEL), TYCOON(Material.GOLD_BLOCK), GRINDER(Material.DIAMOND_PICKAXE), SURVIVOR(Material.TOTEM_OF_UNDYING);

    public final Material icon;

    Board(Material icon) {
        this.icon = icon;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public boolean isReputation() {
        return ordinal() >= HUNTER.ordinal();
    }

    public static Board parse(String input) {
        for (Board b : values()) if (b.id().equalsIgnoreCase(input)) return b;
        return null;
    }

    private static double weight(CheatSMPPlugin p, String path) {
        return p.cfg("reputation").getDouble("categories." + path);
    }

    String sql(CheatSMPPlugin p) {
        return switch (this) {
            case KILLS -> "kills";
            case DEATHS -> "deaths";
            case KDR -> "kills * 1.0 / CASE WHEN deaths < 1 THEN 1 ELSE deaths END";
            case STREAK -> "streak";
            case BESTSTREAK -> "best_streak";
            case MINED -> "blocks_mined";
            case PLAYTIME -> "playtime";
            case MONEY -> "money";
            case RAIDS -> "raids";
            case ASSISTS -> "assists";
            case ELO -> "elo";
            case HUNTER -> "kills * " + weight(p, "hunter.kill-weight") + " + bounties_claimed * " + weight(p, "hunter.bounty-weight");
            case RAIDER -> "raids * " + weight(p, "raider.weight");
            case TYCOON -> "money * " + weight(p, "tycoon.weight");
            case GRINDER -> "blocks_mined * " + weight(p, "grinder.weight");
            case SURVIVOR -> "survival_best * " + weight(p, "survivor.weight");
        };
    }

    public double value(CheatSMPPlugin p, PlayerData d) {
        return switch (this) {
            case KILLS -> d.kills;
            case DEATHS -> d.deaths;
            case KDR -> d.kdr();
            case STREAK -> d.streak;
            case BESTSTREAK -> d.bestStreak;
            case MINED -> d.blocksMined;
            case PLAYTIME -> d.playtime;
            case MONEY -> d.money;
            case RAIDS -> d.raids;
            case ASSISTS -> d.assists;
            case ELO -> d.elo;
            case HUNTER -> d.kills * weight(p, "hunter.kill-weight") + d.bountiesClaimed * weight(p, "hunter.bounty-weight");
            case RAIDER -> d.raids * weight(p, "raider.weight");
            case TYCOON -> d.money * weight(p, "tycoon.weight");
            case GRINDER -> d.blocksMined * weight(p, "grinder.weight");
            case SURVIVOR -> d.survivalBest * weight(p, "survivor.weight");
        };
    }

    public String format(double value) {
        if (this == PLAYTIME) return Text.duration((long) value);
        return String.format(Locale.US, this == KDR || this == MONEY ? "%,.2f" : "%,.0f", value);
    }

    /** Highest-scoring reputation category, or "none". */
    public static String title(CheatSMPPlugin p, PlayerData d) {
        Board best = null;
        for (Board b : values()) {
            if (b.isReputation() && b.value(p, d) > 0 && (best == null || b.value(p, d) > best.value(p, d))) best = b;
        }
        return best == null ? "none" : best.id();
    }
}
