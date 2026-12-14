package xyz.nexoria.cheatsmp.data;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

/** Mutated on the main thread only. */
public final class PlayerData {
    public final UUID uuid;
    public String name;
    public int kills, deaths, streak, bestStreak, raids, bountiesClaimed, assists, elo = 1000;
    public long blocksMined, playtime, survivalBest;
    public double money;

    public PlayerData(UUID uuid, String name) {
        this.uuid = uuid;
        this.name = name;
    }

    static PlayerData from(ResultSet r) throws SQLException {
        PlayerData d = new PlayerData(UUID.fromString(r.getString("uuid")), r.getString("name"));
        d.kills = r.getInt("kills");
        d.deaths = r.getInt("deaths");
        d.streak = r.getInt("streak");
        d.bestStreak = r.getInt("best_streak");
        d.blocksMined = r.getLong("blocks_mined");
        d.playtime = r.getLong("playtime");
        d.money = r.getDouble("money");
        d.raids = r.getInt("raids");
        d.bountiesClaimed = r.getInt("bounties_claimed");
        d.survivalBest = r.getLong("survival_best");
        d.assists = r.getInt("assists");
        d.elo = r.getInt("elo");
        return d;
    }

    Object[] row() {
        return new Object[]{uuid.toString(), name, kills, deaths, streak, bestStreak, blocksMined, playtime, money, raids, bountiesClaimed, survivalBest, assists, elo};
    }

    public double kdr() {
        return (double) kills / Math.max(1, deaths);
    }
}
