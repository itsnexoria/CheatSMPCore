package xyz.nexoria.cheatsmp.module;

import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Coinflip and jackpot; all stakes sit in Wallet escrow. */
public final class GambleModule {
    private record Stake(UUID uuid, String name, double amount, String escrow) {}

    private final CheatSMPPlugin plugin;
    private final Map<UUID, Stake> flips = new HashMap<>();
    private final Set<UUID> busy = new HashSet<>();
    private final List<Stake> pot = new ArrayList<>();
    private int seconds;

    public GambleModule(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean valid(Player p, double amount) {
        var c = plugin.cfg("extras");
        double min = c.getDouble("gambling.minimum"), max = c.getDouble("gambling.maximum");
        if (amount >= min && amount <= max) return true;
        Text.send(plugin, p, "amount-range", "min", min, "max", max);
        return false;
    }

    private double afterTax(double amount) {
        return amount * (1 - plugin.cfg("extras").getDouble("gambling.tax-percent") / 100);
    }

    public void open(Player p, double amount) {
        double value = Math.floor(amount);
        if (!valid(p, value)) return;
        UUID id = p.getUniqueId();
        if (flips.containsKey(id) || !busy.add(id)) { Text.send(plugin, p, "busy"); return; }
        plugin.wallet.hold(p, value, escrow -> {
            busy.remove(id);
            flips.put(id, new Stake(id, p.getName(), value, escrow));
            Text.broadcast(plugin, "cf-open", "player", p.getName(), "amount", value);
        }, () -> busy.remove(id));
    }

    public void cancel(Player p) {
        Stake s = flips.remove(p.getUniqueId());
        if (s == null) { Text.send(plugin, p, "cf-none"); return; }
        plugin.wallet.pay(List.of(s.escrow), s.uuid, s.amount);
        Text.send(plugin, p, "cf-cancel");
    }

    public void accept(Player p, String creator) {
        Stake s = flips.values().stream().filter(f -> f.name.equalsIgnoreCase(creator)).findFirst().orElse(null);
        if (s == null || s.uuid.equals(p.getUniqueId())) { Text.send(plugin, p, "cf-none"); return; }
        if (busy.contains(s.uuid) || !busy.add(p.getUniqueId())) { Text.send(plugin, p, "busy"); return; }
        busy.add(s.uuid); // the creator cannot open another while this one is pending
        flips.remove(s.uuid); // reserved, so nobody else can take it
        plugin.wallet.hold(p, s.amount, escrow -> {
            busy.remove(p.getUniqueId());
            busy.remove(s.uuid);
            boolean creatorWins = ThreadLocalRandom.current().nextBoolean();
            double prize = afterTax(s.amount * 2);
            plugin.wallet.pay(List.of(s.escrow, escrow), creatorWins ? s.uuid : p.getUniqueId(), prize);
            Text.broadcast(plugin, "cf-win", "winner", creatorWins ? s.name : p.getName(), "loser", creatorWins ? p.getName() : s.name, "amount", prize);
        }, () -> {
            busy.remove(p.getUniqueId());
            busy.remove(s.uuid);
            flips.put(s.uuid, s);
        });
    }

    public void join(Player p, double amount) {
        double value = Math.floor(amount);
        if (!valid(p, value)) return;
        if (!busy.add(p.getUniqueId())) { Text.send(plugin, p, "busy"); return; }
        plugin.wallet.hold(p, value, escrow -> {
            busy.remove(p.getUniqueId());
            pot.add(new Stake(p.getUniqueId(), p.getName(), value, escrow));
            Text.broadcast(plugin, "jackpot-join", "player", p.getName(), "amount", value, "pot", total());
        }, () -> busy.remove(p.getUniqueId()));
    }

    private double total() {
        return pot.stream().mapToDouble(Stake::amount).sum();
    }

    private int interval() {
        return Math.max(1, plugin.cfg("extras").getInt("gambling.jackpot-interval-minutes")) * 60;
    }

    public record Offer(UUID uuid, String name, double amount) {}

    public List<Offer> offers() {
        return flips.values().stream().map(s -> new Offer(s.uuid, s.name, s.amount)).toList();
    }

    public double potTotal() {
        return total();
    }

    public int entries() {
        return pot.size();
    }

    public int minutesLeft() {
        return (interval() - seconds + 59) / 60;
    }

    public void status(Player p) {
        Text.send(plugin, p, "jackpot-status", "pot", total(), "players", pot.size(), "minutes", (interval() - seconds + 59) / 60);
    }

    public void tick() {
        if (++seconds < interval()) return;
        seconds = 0;
        if (pot.isEmpty()) return;
        if (pot.stream().map(Stake::uuid).distinct().count() < 2) {
            pot.forEach(s -> plugin.wallet.pay(List.of(s.escrow), s.uuid, s.amount));
            pot.clear();
            return;
        }
        double total = total(), pick = ThreadLocalRandom.current().nextDouble(total);
        Stake winner = pot.get(pot.size() - 1);
        for (Stake s : pot) {
            if ((pick -= s.amount) < 0) { winner = s; break; }
        }
        double prize = afterTax(total);
        plugin.wallet.pay(pot.stream().map(Stake::escrow).toList(), winner.uuid, prize);
        Text.broadcast(plugin, "jackpot-win", "player", winner.name, "amount", prize);
        pot.clear();
    }
}
