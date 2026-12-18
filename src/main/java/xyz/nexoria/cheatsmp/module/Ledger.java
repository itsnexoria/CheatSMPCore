package xyz.nexoria.cheatsmp.module;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;
import java.util.function.Consumer;

/**
 * Every balance change that goes through the economy hook is written to tx_log, labelled by the
 * class that asked for it. Also raises staff alerts for very large changes and rapid item drops.
 */
public final class Ledger implements Listener {
    public record Tx(long at, String type, double amount, String item, int qty) {}

    private final CheatSMPPlugin plugin;
    private String pendingItem = "";
    private int pendingQty, pendingTick = -1;
    private final Map<UUID, ArrayDeque<long[]>> drops = new HashMap<>();
    private final Map<UUID, Long> dropAlerted = new HashMap<>();

    public Ledger(CheatSMPPlugin plugin) {
        this.plugin = plugin;
        long days = plugin.cfg("features").getLong("ledger.retention-days", 30);
        if (days > 0) plugin.db.update("DELETE FROM tx_log WHERE at < ?", System.currentTimeMillis() - days * 86_400_000L);
    }

    /** Names the item for the balance change made later in this same tick. */
    public void note(String item, int qty) {
        pendingItem = item;
        pendingQty = qty;
        pendingTick = Bukkit.getCurrentTick();
    }

    private static String label(String type) {
        return switch (type) {
            case "ShopModule" -> "shop";
            case "OrderModule" -> "order";
            case "BountyModule" -> "bounty";
            case "Wallet" -> "wager";
            case "StatsModule" -> "kill";
            case "QuestModule", "BattlePass" -> "quest";
            case "Contest", "Rewards", "BloodMoon", "Airdrop", "Boss", "Koth" -> "event";
            case "SeasonModule" -> "season";
            case "RecruitModule" -> "recruit";
            case "TravelModule" -> "teleport";
            case "FunModule" -> "daily";
            case "AchievementModule" -> "achievement";
            case "ExtrasModule" -> "fee";
            case "Engagement" -> "reward";
            case "ContractModule" -> "contract";
            case "Challenges" -> "challenge";
            case "TimedRewards" -> "reward";
            default -> type.toLowerCase(Locale.ROOT);
        };
    }

    private static String caller() {
        return StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).walk(frames -> frames
                .map(f -> f.getDeclaringClass().getSimpleName())
                .filter(n -> !n.isEmpty() && !n.equals("Hooks") && !n.equals("Ledger"))
                .findFirst().orElse("other"));
    }

    /** Positive amounts are money in, negative are money out. Main thread. */
    public void record(OfflinePlayer p, double amount) {
        if (!plugin.enabled("ledger") || amount == 0 || Double.isNaN(amount)) return;
        String type = label(caller());
        boolean tagged = pendingTick == Bukkit.getCurrentTick();
        String item = tagged ? pendingItem : "";
        int qty = tagged ? pendingQty : 0;
        String name = p.getName() == null ? "?" : p.getName();
        plugin.db.update("INSERT INTO tx_log (uuid,name,at,type,amount,item,qty) VALUES (?,?,?,?,?,?,?)",
                p.getUniqueId().toString(), name, System.currentTimeMillis(), type, amount, item, qty);
        double alert = plugin.cfg("features").getDouble("ledger.alert-amount", 0);
        if (alert > 0 && Math.abs(amount) >= alert) {
            plugin.staff.alert("tx-alert", "player", name, "amount", Math.round(amount), "type", type);
            plugin.audit("large balance change " + name + " " + Math.round(amount) + " " + type);
        }
    }

    public void recent(UUID uuid, String type, int limit, Consumer<List<Tx>> done) {
        plugin.db.then(plugin.db.call(c -> type == null
                ? Database.query(c, "SELECT at, type, amount, item, qty FROM tx_log WHERE uuid = ? ORDER BY at DESC LIMIT ?",
                        Ledger::map, uuid.toString(), limit)
                : Database.query(c, "SELECT at, type, amount, item, qty FROM tx_log WHERE uuid = ? AND type = ? ORDER BY at DESC LIMIT ?",
                        Ledger::map, uuid.toString(), type, limit)), done, () -> {});
    }

    private static Tx map(java.sql.ResultSet r) throws java.sql.SQLException {
        return new Tx(r.getLong(1), r.getString(2), r.getDouble(3), r.getString(4), r.getInt(5));
    }

    private record Flow(String type, double in, double out, int count) {}

    /** Volume and price movement per item, plus money in and out per source, over the last hours. */
    public void report(CommandSender to, int hours) {
        long since = System.currentTimeMillis() - Math.max(1, hours) * 3_600_000L;
        plugin.db.then(plugin.db.call(c -> {
            List<Flow> flows = Database.query(c, "SELECT type, SUM(CASE WHEN amount > 0 THEN amount ELSE 0 END), "
                    + "SUM(CASE WHEN amount < 0 THEN -amount ELSE 0 END), COUNT(*) FROM tx_log WHERE at > ? GROUP BY type",
                    r -> new Flow(r.getString(1), r.getDouble(2), r.getDouble(3), r.getInt(4)), since);
            List<Tx> items = Database.query(c, "SELECT at, type, amount, item, qty FROM tx_log WHERE at > ? AND item <> '' AND qty > 0 AND type IN ('shop', 'order') ORDER BY at ASC LIMIT 20000",
                    Ledger::map, since);
            return Map.entry(flows, items);
        }), result -> {
            to.sendMessage(Component.text("Economy, last " + hours + "h"));
            result.getKey().stream().sorted(Comparator.comparingDouble((Flow f) -> -(f.in() + f.out()))).forEach(f ->
                    to.sendMessage(Component.text(f.type() + ": in $" + Math.round(f.in()) + ", out $" + Math.round(f.out())
                            + ", net " + Math.round(f.in() - f.out()) + " (" + f.count() + " changes)")));
            Map<String, double[]> byItem = new LinkedHashMap<>();
            for (Tx t : result.getValue()) {
                double[] s = byItem.computeIfAbsent(t.item(), k -> new double[]{0, 0, 0, 0});
                s[0] += t.qty();
                s[1] += Math.abs(t.amount());
                // price movement follows what the server shop charged for purchases
                if (t.type().equals("shop") && t.amount() < 0) {
                    double unit = -t.amount() / t.qty();
                    if (s[2] == 0) s[2] = unit;
                    s[3] = unit;
                }
            }
            byItem.entrySet().stream().sorted((a, b) -> Double.compare(b.getValue()[1], a.getValue()[1])).limit(10).forEach(e -> {
                double[] s = e.getValue();
                String price = s[2] > 0 ? " price " + String.format(Locale.ROOT, "%.2f", s[2]) + " to " + String.format(Locale.ROOT, "%.2f", s[3])
                        + " (" + String.format(Locale.ROOT, "%+.1f", (s[3] - s[2]) / s[2] * 100) + "%)" : "";
                to.sendMessage(Component.text(e.getKey().toLowerCase(Locale.ROOT) + ": " + Math.round(s[0]) + " items, $" + Math.round(s[1]) + price));
            });
            if (result.getValue().isEmpty()) to.sendMessage(Component.text("No item trades in that time."));
        }, () -> Text.send(plugin, to, "db-error"));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (!plugin.enabled("ledger")) return;
        int threshold = plugin.cfg("features").getInt("ledger.alert-rapid-drops", 0);
        if (threshold <= 0) return;
        long now = System.currentTimeMillis(), window = plugin.cfg("features").getLong("ledger.alert-window-seconds", 10) * 1000;
        Player p = e.getPlayer();
        ArrayDeque<long[]> recent = drops.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
        recent.addLast(new long[]{now, e.getItemDrop().getItemStack().getAmount()});
        while (!recent.isEmpty() && now - recent.peekFirst()[0] > window) recent.removeFirst();
        long total = recent.stream().mapToLong(d -> d[1]).sum();
        if (total < threshold || now - dropAlerted.getOrDefault(p.getUniqueId(), 0L) < window) return;
        dropAlerted.put(p.getUniqueId(), now);
        plugin.staff.alert("drop-alert", "player", p.getName(), "count", total, "seconds", window / 1000);
        plugin.audit("rapid drops " + p.getName() + " " + total);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        drops.remove(e.getPlayer().getUniqueId());
        dropAlerted.remove(e.getPlayer().getUniqueId());
    }
}
