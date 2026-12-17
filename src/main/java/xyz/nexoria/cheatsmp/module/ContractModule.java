package xyz.nexoria.cheatsmp.module;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.util.Text;

import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * Contracts: a player escrows a reward for killing a named player or a number of one kind of mob.
 * Hunters accept one at a time, progress is counted as they kill, and the reward is paid (less a
 * tax) when the count is reached. Unfinished contracts refund the poster when they expire.
 */
public final class ContractModule {
    public static final class Contract {
        public String id, posterName, kind, subject, hunterName = "";
        public UUID poster, subjectId, hunter;
        public int amount, progress;
        public double reward;
        public long expires;
        boolean busy;

        public boolean open() {
            return hunter == null;
        }
    }

    private final CheatSMPPlugin plugin;
    private final Map<String, Contract> contracts = new LinkedHashMap<>();
    private final Set<UUID> posting = new HashSet<>();

    public ContractModule(CheatSMPPlugin plugin) throws Exception {
        this.plugin = plugin;
        plugin.db.call(c -> Database.query(c, "SELECT id, poster, poster_name, kind, subject, subject_id, amount, reward, expires, hunter, hunter_name, progress FROM contracts", r -> {
            Contract k = new Contract();
            k.id = r.getString(1);
            k.poster = UUID.fromString(r.getString(2));
            k.posterName = r.getString(3);
            k.kind = r.getString(4);
            k.subject = r.getString(5);
            k.subjectId = r.getString(6).isEmpty() ? null : UUID.fromString(r.getString(6));
            k.amount = r.getInt(7);
            k.reward = r.getDouble(8);
            k.expires = r.getLong(9);
            k.hunter = r.getString(10).isEmpty() ? null : UUID.fromString(r.getString(10));
            k.hunterName = r.getString(11);
            k.progress = r.getInt(12);
            return k;
        })).get(10, TimeUnit.SECONDS).forEach(k -> contracts.put(k.id, k));
    }

    private ConfigurationSection config() {
        return plugin.cfg("features").getConfigurationSection("contracts");
    }

    private double tax() {
        return Math.max(0, Math.min(90, plugin.cfg("features").getDouble("contracts.tax-percent", 5)));
    }

    public List<Contract> board() {
        return contracts.values().stream().filter(k -> k.open() && k.expires > System.currentTimeMillis())
                .sorted(Comparator.comparingDouble((Contract k) -> -k.reward)).toList();
    }

    public List<Contract> mine(UUID who) {
        return contracts.values().stream().filter(k -> k.poster.equals(who) || who.equals(k.hunter))
                .sorted(Comparator.comparingLong((Contract k) -> k.expires)).toList();
    }

    public Contract get(String id) {
        return contracts.get(id);
    }

    // ---- commands ----

    /** /contract [post <player|mob> <target> <amount> <reward> [hours] | accept <id> | cancel <id> | abandon] */
    public void command(Player p, String[] a) {
        if (!plugin.enabled("contracts")) { Text.send(plugin, p, "module-disabled"); return; }
        if (a.length == 0) {
            if (plugin.enabled("gui")) plugin.contractMenu.open(p, false, 0);
            else usage(p);
            return;
        }
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "post" -> {
                if (a.length < 5) { usage(p); return; }
                try {
                    post(p, a[1].toLowerCase(Locale.ROOT), a[2], Integer.parseInt(a[3]), Double.parseDouble(a[4]),
                            a.length > 5 ? Integer.parseInt(a[5]) : config().getInt("default-hours", 24));
                } catch (NumberFormatException e) {
                    usage(p);
                }
            }
            case "accept" -> { if (a.length > 1) accept(p, a[1]); else usage(p); }
            case "cancel" -> { if (a.length > 1) cancel(p, a[1]); else usage(p); }
            case "abandon" -> abandon(p);
            default -> usage(p);
        }
    }

    private void usage(Player p) {
        Text.send(plugin, p, "usage", "text", "/contract post <player|mob> <name|type> <amount> <reward> [hours] | accept <id> | cancel <id> | abandon");
    }

    public void post(Player p, String kind, String subject, int amount, double reward, int hours) {
        var cfg = config();
        if (!plugin.hooks.hasEconomy()) { Text.send(plugin, p, "too-poor"); return; }
        if (!kind.equals("player") && !kind.equals("mob")) { usage(p); return; }
        if (!(reward >= cfg.getDouble("min-reward", 500)) || reward > cfg.getDouble("max-reward", 1_000_000)) {
            Text.send(plugin, p, "contract-reward", "min", cfg.getDouble("min-reward", 500), "max", cfg.getDouble("max-reward", 1_000_000));
            return;
        }
        if (amount < 1 || amount > cfg.getInt("max-kills", 25)) { Text.send(plugin, p, "contract-amount", "max", cfg.getInt("max-kills", 25)); return; }
        long open = contracts.values().stream().filter(k -> k.poster.equals(p.getUniqueId())).count();
        if (open >= cfg.getInt("max-open-per-player", 3)) { Text.send(plugin, p, "contract-limit"); return; }
        long expires = System.currentTimeMillis() + Math.max(1, Math.min(hours, cfg.getInt("max-hours", 72))) * 3_600_000L;
        if (!posting.add(p.getUniqueId())) { Text.send(plugin, p, "busy"); return; }
        if (kind.equals("mob")) {
            EntityType type;
            try {
                type = EntityType.valueOf(subject.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                posting.remove(p.getUniqueId());
                Text.send(plugin, p, "contract-mob");
                return;
            }
            if (type == EntityType.PLAYER || !type.isAlive()) { posting.remove(p.getUniqueId()); Text.send(plugin, p, "contract-mob"); return; }
            store(p, "MOB", type.name(), null, amount, reward, expires);
            return;
        }
        plugin.data.find(subject, d -> {
            if (d == null) { posting.remove(p.getUniqueId()); Text.send(plugin, p, "unknown-player"); return; }
            if (d.uuid.equals(p.getUniqueId())) { posting.remove(p.getUniqueId()); Text.send(plugin, p, "contract-self"); return; }
            store(p, "PLAYER", d.name, d.uuid, amount, reward, expires);
        });
    }

    private void store(Player p, String kind, String subject, UUID subjectId, int amount, double reward, long expires) {
        plugin.ledger.note(subject, amount);
        if (!plugin.hooks.withdraw(p, reward)) {
            posting.remove(p.getUniqueId());
            Text.send(plugin, p, "too-poor");
            return;
        }
        Contract k = new Contract();
        k.id = UUID.randomUUID().toString().substring(0, 8);
        k.poster = p.getUniqueId();
        k.posterName = p.getName();
        k.kind = kind;
        k.subject = subject;
        k.subjectId = subjectId;
        k.amount = amount;
        k.reward = reward;
        k.expires = expires;
        plugin.db.then(plugin.db.update("INSERT INTO contracts (id,poster,poster_name,kind,subject,subject_id,amount,reward,expires,hunter,hunter_name,progress) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                k.id, k.poster.toString(), k.posterName, kind, subject, subjectId == null ? "" : subjectId.toString(), amount, reward, expires, "", "", 0), rows -> {
            posting.remove(p.getUniqueId());
            contracts.put(k.id, k);
            Text.send(plugin, p, "contract-posted", "id", k.id, "reward", reward);
            plugin.audit(p.getName() + " contract " + k.id + " " + kind + " " + subject + " x" + amount + " $" + reward);
        }, () -> {
            posting.remove(p.getUniqueId());
            plugin.hooks.deposit(p, reward);
            Text.send(plugin, p, "db-error");
        });
    }

    public void accept(Player p, String id) {
        Contract k = contracts.get(id);
        if (k == null || !k.open() || k.busy || k.expires <= System.currentTimeMillis()) { Text.send(plugin, p, "busy"); return; }
        if (k.poster.equals(p.getUniqueId()) || p.getUniqueId().equals(k.subjectId)) { Text.send(plugin, p, "contract-self"); return; }
        long active = contracts.values().stream().filter(o -> p.getUniqueId().equals(o.hunter)).count();
        if (active >= config().getInt("max-active", 1)) { Text.send(plugin, p, "contract-active"); return; }
        k.busy = true;
        plugin.db.then(plugin.db.update("UPDATE contracts SET hunter = ?, hunter_name = ?, progress = 0 WHERE id = ? AND hunter = ''", p.getUniqueId().toString(), p.getName(), id), rows -> {
            k.busy = false;
            if (rows == 0) { Text.send(plugin, p, "busy"); return; }
            k.hunter = p.getUniqueId();
            k.hunterName = p.getName();
            k.progress = 0;
            Text.send(plugin, p, "contract-accepted", "id", id, "what", describe(k));
            Player poster = Bukkit.getPlayer(k.poster);
            if (poster != null) Text.send(plugin, poster, "contract-taken", "id", id, "player", p.getName());
        }, () -> { k.busy = false; Text.send(plugin, p, "db-error"); });
    }

    public void abandon(Player p) {
        Contract k = contracts.values().stream().filter(o -> p.getUniqueId().equals(o.hunter)).findFirst().orElse(null);
        if (k == null || k.busy) { Text.send(plugin, p, "busy"); return; }
        k.busy = true;
        plugin.db.then(plugin.db.update("UPDATE contracts SET hunter = '', hunter_name = '', progress = 0 WHERE id = ? AND hunter = ?", k.id, p.getUniqueId().toString()), rows -> {
            k.busy = false;
            if (rows > 0) { k.hunter = null; k.hunterName = ""; k.progress = 0; }
            Text.send(plugin, p, "done");
        }, () -> { k.busy = false; Text.send(plugin, p, "db-error"); });
    }

    public void cancel(Player p, String id) {
        Contract k = contracts.get(id);
        if (k == null || k.busy || !k.poster.equals(p.getUniqueId())) { Text.send(plugin, p, "busy"); return; }
        if (k.progress > 0) { Text.send(plugin, p, "contract-started"); return; }
        end(k, "cancelled");
    }

    // ---- progress ----

    /** Called for every credited (non-farmed) player kill. */
    public void onKill(Player killer, UUID victim, String victimName) {
        if (!plugin.enabled("contracts")) return;
        for (Contract k : List.copyOf(contracts.values())) {
            if (k.kind.equals("PLAYER") && killer.getUniqueId().equals(k.hunter) && victim.equals(k.subjectId)) advance(k, killer);
        }
    }

    public void onMobKill(Player killer, EntityType type) {
        if (contracts.isEmpty() || !plugin.enabled("contracts")) return;
        for (Contract k : List.copyOf(contracts.values())) {
            if (k.kind.equals("MOB") && killer.getUniqueId().equals(k.hunter) && k.subject.equals(type.name())) advance(k, killer);
        }
    }

    private void advance(Contract k, Player hunter) {
        if (k.busy || k.expires <= System.currentTimeMillis()) return;
        k.progress++;
        if (k.progress < k.amount) {
            plugin.db.update("UPDATE contracts SET progress = ? WHERE id = ?", k.progress, k.id);
            hunter.sendActionBar(Component.text("Contract " + k.id + ": " + k.progress + " / " + k.amount));
            return;
        }
        k.busy = true;
        plugin.db.then(plugin.db.update("DELETE FROM contracts WHERE id = ? AND hunter = ?", k.id, hunter.getUniqueId().toString()), rows -> {
            if (rows == 0) { k.busy = false; return; }
            contracts.remove(k.id);
            double pay = k.reward * (1 - tax() / 100);
            plugin.ledger.note(k.subject, k.amount);
            plugin.hooks.deposit(Bukkit.getOfflinePlayer(hunter.getUniqueId()), pay);
            Text.send(plugin, hunter, "contract-done", "id", k.id, "money", Math.round(pay * 100) / 100.0);
            Player poster = Bukkit.getPlayer(k.poster);
            if (poster != null) Text.send(plugin, poster, "contract-poster-done", "id", k.id, "player", hunter.getName());
            plugin.audit("contract " + k.id + " done by " + hunter.getName() + " for " + k.posterName + " $" + k.reward);
            plugin.quests.progress(hunter, "CONTRACT", 1);
        }, () -> { k.busy = false; });
    }

    // ---- ending ----

    private void end(Contract k, String why) {
        k.busy = true;
        plugin.db.then(plugin.db.update("DELETE FROM contracts WHERE id = ?", k.id), rows -> {
            contracts.remove(k.id);
            plugin.ledger.note(k.subject, k.amount);
            plugin.hooks.deposit(Bukkit.getOfflinePlayer(k.poster), k.reward);
            Player poster = Bukkit.getPlayer(k.poster);
            if (poster != null) Text.send(plugin, poster, "contract-" + why, "id", k.id, "money", k.reward);
            Player hunter = k.hunter == null ? null : Bukkit.getPlayer(k.hunter);
            if (hunter != null) Text.send(plugin, hunter, "contract-ended", "id", k.id);
        }, () -> k.busy = false);
    }

    /** Once a minute: refund contracts that ran out of time. */
    public void tickMinute() {
        long now = System.currentTimeMillis();
        for (Contract k : List.copyOf(contracts.values())) {
            if (k.expires <= now && !k.busy) end(k, "expired");
        }
    }

    public static String describe(Contract k) {
        if (k.kind.equals("PLAYER")) return k.amount + "x kill " + k.subject;
        return k.amount + "x " + k.subject.toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
