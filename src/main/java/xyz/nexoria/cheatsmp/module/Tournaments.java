package xyz.nexoria.cheatsmp.module;

import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.command.CommandNames;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.Bracket;
import xyz.nexoria.cheatsmp.util.Text;

import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.function.Consumer;

/**
 * Single-elimination duel tournaments. Players sign up, are seeded by rating, and play one match at a
 * time in the duel arena. Results are reported automatically; no-shows forfeit and drawn matches are replayed.
 */
public final class Tournaments {
    public enum Phase { IDLE, SIGNUP, RUNNING }

    public static final class Entrant {
        public final UUID id;
        public final String name;
        public final int elo;
        public int seed;
        double paid;

        Entrant(UUID id, String name, int elo) {
            this.id = id;
            this.name = name;
            this.elo = elo;
        }
    }

    public static final class Match {
        public Entrant a, b, winner;
        public boolean live, bye;
        int replays;
    }

    private static final String PATH = "tournaments.";

    private final CheatSMPPlugin plugin;
    private Phase phase = Phase.IDLE;
    private final Map<UUID, Entrant> entrants = new LinkedHashMap<>();
    private final List<List<Match>> rounds = new ArrayList<>();
    private final List<Entrant> semiLosers = new ArrayList<>();
    private int round, totalRounds, generation, lastMinute = -1;
    private long startsAt;
    private double pool;

    public Tournaments(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    // ---- read-only view for the menu ----

    public Phase phase() { return phase; }
    public long startsAt() { return startsAt; }
    public double pool() { return pool; }
    public int currentRound() { return round; }
    public int totalRounds() { return totalRounds; }
    public List<Entrant> entrants() { return List.copyOf(entrants.values()); }
    public List<List<Match>> rounds() { return rounds; }
    public boolean joined(UUID id) { return entrants.containsKey(id); }
    public String title() { return plugin.cfg("features").getString(PATH + "title", "Duel Tournament"); }
    public int max() { return Math.max(2, Math.min(32, plugin.cfg("features").getInt(PATH + "max-players", 16))); }
    public int min() { return Math.max(2, plugin.cfg("features").getInt(PATH + "min-players", 4)); }
    public double fee() { return Math.max(0, plugin.cfg("features").getDouble(PATH + "entry-fee", 0)); }
    public double firstPrize() { return plugin.cfg("features").getDouble(PATH + "prizes.first", 0); }
    private int seconds(String key, int fallback) { return Math.max(1, plugin.cfg("features").getInt(PATH + key, fallback)); }

    // ---- signup ----

    /** Opens signups that close after signup-minutes. */
    public boolean open(CommandSender by) {
        return open(by, System.currentTimeMillis() + seconds("signup-minutes", 5) * 60_000L);
    }

    private boolean open(CommandSender by, long start) {
        if (phase != Phase.IDLE) { if (by != null) Text.send(plugin, by, "busy"); return false; }
        if (!plugin.duels.arenaReady()) { if (by != null) Text.send(plugin, by, "tournament-no-arena"); return false; }
        reset();
        phase = Phase.SIGNUP;
        startsAt = start;
        int gen = generation;
        long delay = Math.max(40L, (start - System.currentTimeMillis()) / 50);
        Bukkit.getScheduler().runTaskLater(plugin, () -> begin(gen), delay);
        if (delay > 1300) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (gen == generation && phase == Phase.SIGNUP) Text.broadcast(plugin, "tournament-closing", "title", title());
            }, delay - 1200);
        }
        long minutes = Math.max(1, (start - System.currentTimeMillis() + 30_000) / 60_000);
        Bukkit.broadcast(Text.msg(plugin, "tournament-open", "title", title(), "minutes", minutes, "fee", fee(), "prize", firstPrize())
                .clickEvent(ClickEvent.runCommand("/" + CommandNames.resolve("tournament join"))));
        return true;
    }

    public void join(Player p) {
        if (phase != Phase.SIGNUP) { Text.send(plugin, p, "tournament-none"); return; }
        if (entrants.containsKey(p.getUniqueId())) { Text.send(plugin, p, "tournament-in"); return; }
        if (entrants.size() >= max()) { Text.send(plugin, p, "tournament-full"); return; }
        if (plugin.duels.inDuel(p)) { Text.send(plugin, p, "tournament-busy"); return; }
        double fee = fee();
        if (fee > 0) {
            plugin.ledger.note("tournament", 1);
            if (!plugin.hooks.hasEconomy() || !plugin.hooks.withdraw(p, fee)) { Text.send(plugin, p, "too-poor"); return; }
        }
        var data = plugin.data.get(p.getUniqueId());
        Entrant e = new Entrant(p.getUniqueId(), p.getName(), data == null ? 1000 : data.elo);
        e.paid = fee;
        pool += fee;
        entrants.put(e.id, e);
        Text.send(plugin, p, "tournament-joined", "title", title(), "count", entrants.size(), "max", max());
    }

    public void leave(Player p) {
        Entrant e = phase == Phase.SIGNUP ? entrants.remove(p.getUniqueId()) : null;
        if (e == null) { Text.send(plugin, p, "tournament-none"); return; }
        pool -= e.paid;
        refund(e);
        Text.send(plugin, p, "tournament-left");
    }

    private void refund(Entrant e) {
        if (e.paid <= 0 || !plugin.hooks.hasEconomy()) return;
        plugin.ledger.note("tournament", 1);
        plugin.hooks.deposit(Bukkit.getOfflinePlayer(e.id), e.paid);
        Player online = Bukkit.getPlayer(e.id);
        if (online != null) Text.send(plugin, online, "tournament-refund", "money", e.paid);
        e.paid = 0;
    }

    // ---- bracket ----

    /** Starts the bracket now. Called by the signup timer or by staff. */
    public void begin(int gen) {
        if (gen != generation || phase != Phase.SIGNUP) return;
        for (Entrant e : List.copyOf(entrants.values())) {
            if (Bukkit.getPlayer(e.id) == null) {
                pool -= e.paid;
                refund(e);
                entrants.remove(e.id);
            }
        }
        if (entrants.size() < min()) {
            cancel("not enough players (" + entrants.size() + " of " + min() + ")");
            return;
        }
        List<Entrant> sorted = new ArrayList<>(entrants.values());
        sorted.sort(Comparator.comparingInt((Entrant e) -> -e.elo));
        for (int i = 0; i < sorted.size(); i++) sorted.get(i).seed = i + 1;
        int size = Bracket.size(sorted.size());
        totalRounds = Bracket.rounds(size);
        int[] order = Bracket.order(size);
        List<Match> first = new ArrayList<>();
        for (int i = 0; i < size; i += 2) first.add(match(bySeed(sorted, order[i]), bySeed(sorted, order[i + 1])));
        rounds.add(first);
        round = 0;
        phase = Phase.RUNNING;
        Text.broadcast(plugin, "tournament-start", "title", title(), "players", sorted.size());
        startRound();
    }

    public void beginNow() {
        begin(generation);
    }

    private static Entrant bySeed(List<Entrant> sorted, int seed) {
        return seed <= sorted.size() ? sorted.get(seed - 1) : null;
    }

    private static Match match(Entrant a, Entrant b) {
        Match m = new Match();
        m.a = a;
        m.b = b;
        if (a == null || b == null) {
            m.bye = true;
            m.winner = a != null ? a : b;
        }
        return m;
    }

    private static Entrant higher(Match m) {
        return m.a.seed <= m.b.seed ? m.a : m.b;
    }

    private static Entrant loser(Match m) {
        return m.winner == m.a ? m.b : m.a;
    }

    private void startRound() {
        List<Match> matches = rounds.get(round);
        Text.broadcast(plugin, "tournament-round", "round", round + 1, "rounds", totalRounds, "matches", matches.stream().filter(m -> !m.bye).count());
        int gen = generation;
        Bukkit.getScheduler().runTaskLater(plugin, () -> pump(gen), (round == 0 ? 5 : seconds("round-pause-seconds", 30)) * 20L);
    }

    private void pump(int gen) {
        if (gen != generation || phase != Phase.RUNNING) return;
        Match next = rounds.get(round).stream().filter(m -> m.winner == null).findFirst().orElse(null);
        if (next == null) { roundDone(); return; }
        int prep = Math.max(5, seconds("prep-seconds", 20));
        Text.broadcast(plugin, "tournament-next", "a", next.a.name, "b", next.b.name, "seconds", prep);
        for (Entrant e : List.of(next.a, next.b)) {
            Player p = Bukkit.getPlayer(e.id);
            if (p != null) Text.send(plugin, p, "tournament-ready");
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> launch(next, gen, 0), prep * 20L);
    }

    private void launch(Match m, int gen, int tries) {
        if (gen != generation || phase != Phase.RUNNING || m.winner != null) return;
        Player a = Bukkit.getPlayer(m.a.id), b = Bukkit.getPlayer(m.b.id);
        if (a == null || b == null) {
            Entrant winner = a != null ? m.a : b != null ? m.b : higher(m);
            forfeit(m, winner, winner == m.a ? m.b : m.a, gen);
            return;
        }
        String kit = plugin.cfg("features").getString(PATH + "kit", "");
        boolean started = plugin.duels.startMatch(a, b, kit, winner -> {
            if (gen != generation) return;
            Bukkit.getScheduler().runTask(plugin, () -> result(m, winner, gen));
        });
        if (started) { m.live = true; return; }
        if (tries < 3) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> launch(m, gen, tries + 1), 200L);
            return;
        }
        // still busy after three tries: the player stuck in another duel forfeits
        Entrant busy = plugin.duels.inDuel(a) ? m.a : plugin.duels.inDuel(b) ? m.b : null;
        Entrant winner = busy == null ? higher(m) : busy == m.a ? m.b : m.a;
        forfeit(m, winner, winner == m.a ? m.b : m.a, gen);
    }

    private void forfeit(Match m, Entrant winner, Entrant loser, int gen) {
        m.winner = winner;
        Text.broadcast(plugin, "tournament-forfeit", "winner", winner.name, "loser", loser.name);
        later(gen);
    }

    private void result(Match m, UUID winner, int gen) {
        if (gen != generation || phase != Phase.RUNNING || m.winner != null) return;
        m.live = false;
        if (winner == null) {
            m.replays++;
            int max = Math.max(0, plugin.cfg("features").getInt(PATH + "max-replays", 2));
            if (m.replays <= max) {
                Text.broadcast(plugin, "tournament-replay", "a", m.a.name, "b", m.b.name, "n", m.replays, "max", max);
                Bukkit.getScheduler().runTaskLater(plugin, () -> launch(m, gen, 0), seconds("between-matches-seconds", 10) * 20L);
                return;
            }
            m.winner = higher(m);
            Text.broadcast(plugin, "tournament-tiebreak", "winner", m.winner.name);
            later(gen);
            return;
        }
        m.winner = winner.equals(m.a.id) ? m.a : m.b;
        Text.broadcast(plugin, "tournament-result", "winner", m.winner.name, "loser", loser(m).name, "round", round + 1);
        later(gen);
    }

    private void later(int gen) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> pump(gen), seconds("between-matches-seconds", 10) * 20L);
    }

    private void roundDone() {
        List<Match> matches = rounds.get(round);
        if (matches.size() == 1) { finish(matches.get(0)); return; }
        if (matches.size() == 2) {
            for (Match m : matches) if (!m.bye) semiLosers.add(loser(m));
        }
        List<Match> next = new ArrayList<>();
        for (int i = 0; i < matches.size(); i += 2) next.add(match(matches.get(i).winner, matches.get(i + 1).winner));
        rounds.add(next);
        round++;
        startRound();
    }

    private void finish(Match last) {
        Entrant champion = last.winner, second = loser(last);
        var cfg = plugin.cfg("features");
        List<Double> share = cfg.getDoubleList(PATH + "pool-share");
        while (share.size() < 3) share = List.of(0.6, 0.25, 0.15);
        double first = cfg.getDouble(PATH + "prizes.first") + pool * share.get(0);
        double runnerUp = cfg.getDouble(PATH + "prizes.second") + pool * share.get(1);
        double third = cfg.getDouble(PATH + "prizes.third") + (semiLosers.isEmpty() ? 0 : pool * share.get(2) / semiLosers.size());
        pay(champion, first);
        pay(second, runnerUp);
        for (Entrant e : semiLosers) pay(e, third);
        for (String command : cfg.getStringList(PATH + "champion-commands")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("{player}", champion.name));
        }
        Text.broadcast(plugin, "tournament-champion", "title", title(), "name", champion.name, "second", second.name, "prize", Math.round(first));
        plugin.audit("tournament " + title() + " won by " + champion.name + ", " + entrants.size() + " players, pool " + pool);
        plugin.db.update("INSERT INTO tournament_log (at, title, champion, runner_up, players, pool) VALUES (?,?,?,?,?,?)",
                System.currentTimeMillis(), title(), champion.name, second.name, entrants.size(), pool);
        Player online = Bukkit.getPlayer(champion.id);
        if (online != null) plugin.quests.progress(online, "TOURNAMENT", 1);
        reset();
    }

    private void pay(Entrant e, double amount) {
        if (amount <= 0 || !plugin.hooks.hasEconomy()) return;
        plugin.ledger.note("tournament", 1);
        plugin.hooks.deposit(Bukkit.getOfflinePlayer(e.id), amount);
        Player online = Bukkit.getPlayer(e.id);
        if (online != null) Text.send(plugin, online, "tournament-prize", "money", Math.round(amount));
    }

    // ---- ending early ----

    public void cancel(String reason) {
        cancel(reason, true);
    }

    private void cancel(String reason, boolean endMatches) {
        if (phase == Phase.IDLE) return;
        generation++;
        // on shutdown the duel module restores everyone itself, and tasks can no longer be scheduled
        if (endMatches) {
            for (List<Match> matches : rounds) {
                for (Match m : matches) {
                    if (!m.live) continue;
                    plugin.duels.cancelMatch(m.a.id);
                    plugin.duels.cancelMatch(m.b.id);
                }
            }
        }
        for (Entrant e : entrants.values()) refund(e);
        Text.broadcast(plugin, "tournament-cancelled", "reason", reason);
        reset();
    }

    /** Server stopping: fees go back, because nothing is kept across a restart. */
    public void shutdown() {
        if (phase != Phase.IDLE) cancel("the server is restarting", false);
    }

    private void reset() {
        generation++;
        phase = Phase.IDLE;
        entrants.clear();
        rounds.clear();
        semiLosers.clear();
        round = 0;
        pool = 0;
    }

    // ---- schedule ----

    public void tickMinute() {
        if (!plugin.enabled("tournaments")) return;
        ZonedDateTime now = ZonedDateTime.now();
        int minute = now.getHour() * 60 + now.getMinute();
        if (minute == lastMinute) return;
        int m = lastMinute < 0 ? minute : (lastMinute + 1) % 1440;
        lastMinute = minute;
        // handle every minute since the last check, because the timer can drift
        for (int steps = 0; steps < 3; steps++) {
            check(m);
            if (m == minute) break;
            m = (m + 1) % 1440;
        }
    }

    private void check(int minuteOfDay) {
        int signup = seconds("signup-minutes", 5);
        List<Integer> remind = plugin.cfg("features").getIntegerList(PATH + "schedule.remind-minutes");
        for (String text : plugin.cfg("features").getStringList(PATH + "schedule.times")) {
            int until = untilStart(text, minuteOfDay);
            if (until < 0) continue;
            if (until == signup && phase == Phase.IDLE) open(null, System.currentTimeMillis() + until * 60_000L);
            if (until > signup && remind.contains(until)) Text.broadcast(plugin, "tournament-reminder", "title", title(), "minutes", until);
        }
    }

    private static int untilStart(String text, int minuteOfDay) {
        try {
            LocalTime time = LocalTime.parse(text.trim());
            return (time.getHour() * 60 + time.getMinute() - minuteOfDay + 1440) % 1440;
        } catch (DateTimeParseException e) {
            return -1;
        }
    }

    /** Text such as "19:00, in 2h 5m" for the next scheduled bracket, or empty. */
    public String nextScheduled() {
        ZonedDateTime now = ZonedDateTime.now();
        int minute = now.getHour() * 60 + now.getMinute(), best = -1;
        String label = "";
        for (String text : plugin.cfg("features").getStringList(PATH + "schedule.times")) {
            int until = untilStart(text, minute);
            if (until >= 0 && (best < 0 || until < best)) { best = until; label = text.trim(); }
        }
        return best < 0 ? "" : label + ", in " + (best >= 60 ? best / 60 + "h " + best % 60 + "m" : best + "m");
    }

    public void history(Consumer<List<String>> done) {
        plugin.db.then(plugin.db.call(c -> Database.query(c, "SELECT at, title, champion, runner_up, players FROM tournament_log ORDER BY at DESC LIMIT 8",
                r -> java.time.Instant.ofEpochMilli(r.getLong(1)).atZone(java.time.ZoneId.systemDefault()).toLocalDate() + " <white>" + r.getString(3)
                        + " <gray>beat " + r.getString(4) + " (" + r.getInt(5) + " players)")), done, () -> done.accept(List.of()));
    }

    // ---- /tournament ----

    public void command(Player p, String[] a) {
        if (!plugin.enabled("tournaments")) { Text.send(plugin, p, "module-disabled"); return; }
        String sub = a.length == 0 ? "" : a[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "join" -> join(p);
            case "leave" -> leave(p);
            case "create", "start", "cancel" -> {
                if (!p.hasPermission("cheatsmp.admin.tournament")) { Text.send(plugin, p, "no-permission"); return; }
                if (sub.equals("create")) open(p);
                else if (sub.equals("start")) { if (phase == Phase.SIGNUP) beginNow(); else Text.send(plugin, p, "busy"); }
                else cancel("cancelled by staff");
            }
            default -> plugin.tournamentMenu.open(p, -1);
        }
    }
}
