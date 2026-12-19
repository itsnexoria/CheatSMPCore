package xyz.nexoria.cheatsmp.gui;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.module.Board;
import xyz.nexoria.cheatsmp.module.Tournaments;
import xyz.nexoria.cheatsmp.module.Tournaments.Entrant;
import xyz.nexoria.cheatsmp.module.Tournaments.Match;
import xyz.nexoria.cheatsmp.module.Tournaments.Phase;

import java.util.*;

/** Signup list while it is open, then the bracket round by round, with a spectate button on live matches. */
public final class TournamentMenu {
    private final CheatSMPPlugin plugin;

    public TournamentMenu(CheatSMPPlugin plugin) {
        this.plugin = plugin;
    }

    private static int listSlot(int index) {
        return 10 + index + (index / 7) * 2;
    }

    private static int matchSlot(int index) {
        return 19 + index + (index / 7) * 2;
    }

    private ItemStack head(String name, UUID owner, String display, List<String> lore) {
        ItemStack stack = new ItemStack(Material.PLAYER_HEAD);
        if (owner != null && stack.getItemMeta() instanceof SkullMeta meta) {
            meta.setOwningPlayer(Bukkit.getOfflinePlayer(owner));
            stack.setItemMeta(meta);
        }
        return Gui.style(stack, display, lore);
    }

    private static String roundName(int index, int total) {
        int fromEnd = total - 1 - index;
        return fromEnd == 0 ? "Final" : fromEnd == 1 ? "Semi-finals" : fromEnd == 2 ? "Quarter-finals" : "Round " + (index + 1);
    }

    /** view is the round to show, or -1 for the one being played. */
    public void open(Player p, int view) {
        Tournaments t = plugin.tournaments;
        t.history(history -> {
            if (!p.isOnline()) return;
            Gui.Page menu = plugin.gui.page(t.title(), 6);
            Phase phase = t.phase();
            boolean staff = p.hasPermission("cheatsmp.admin.tournament");
            if (phase == Phase.IDLE) {
                String next = t.nextScheduled();
                menu.set(22, Gui.icon(Material.TRIDENT, "<gold><bold>" + t.title(), "No tournament right now", next.isEmpty() ? "None scheduled" : "Next: <white>" + next));
                if (staff) menu.button(52, Gui.icon(Material.LIME_DYE, "<green>Open signups", "Starts the signup timer"), c -> { t.open(p); reopen(p, -1); });
            } else if (phase == Phase.SIGNUP) {
                long minutes = Math.max(0, (t.startsAt() - System.currentTimeMillis()) / 60_000);
                menu.set(4, Gui.icon(Material.TRIDENT, "<gold><bold>" + t.title(), "Signups close in <white>" + minutes + "m", "Players <white>" + t.entrants().size() + "<gray>/<white>" + t.max(),
                        t.fee() > 0 ? "Entry fee <green>$" + Board.MONEY.format(t.fee()) : "Free entry", "Winner earns <green>$" + Board.MONEY.format(t.firstPrize() + t.pool() * 0.6)));
                List<Entrant> list = t.entrants();
                for (int i = 0; i < Math.min(28, list.size()); i++) {
                    Entrant e = list.get(i);
                    menu.set(listSlot(i), head(e.name, e.id, "<yellow>" + e.name, List.of("Rating <white>" + e.elo)));
                }
                boolean in = t.joined(p.getUniqueId());
                menu.button(47, in ? Gui.icon(Material.RED_DYE, "<red>Leave", "Your fee is refunded") : Gui.icon(Material.LIME_DYE, "<green>Join", "Seeded by your rating"),
                        c -> { if (in) t.leave(p); else t.join(p); reopen(p, -1); });
                if (staff) {
                    menu.button(52, Gui.icon(Material.CLOCK, "<yellow>Start now", "Close signups and begin"), c -> { t.beginNow(); reopen(p, -1); });
                    menu.button(53, Gui.icon(Material.BARRIER, "<red>Cancel", "Fees are refunded"), c -> { t.cancel("cancelled by staff"); reopen(p, -1); });
                }
            } else {
                List<List<Match>> rounds = t.rounds();
                int shown = Math.max(0, Math.min(view < 0 ? t.currentRound() : view, rounds.size() - 1));
                int total = Math.max(rounds.size(), 1);
                menu.set(4, Gui.icon(Material.TRIDENT, "<gold><bold>" + t.title(), "Round <white>" + (t.currentRound() + 1), "Players <white>" + t.entrants().size()));
                int roundsInBracket = Math.max(t.totalRounds(), rounds.size());
                for (int i = 0; i < Math.min(7, roundsInBracket); i++) {
                    int index = i;
                    ItemStack tab = Gui.icon(i == shown ? Material.LIME_DYE : Material.PAPER, (i == shown ? "<green>" : "<white>") + roundName(i, roundsInBracket),
                            i == t.currentRound() ? "Being played now" : i < t.currentRound() ? "Finished" : "Not started");
                    if (i < rounds.size()) menu.button(10 + i, tab, c -> open(p, index));
                    else menu.set(10 + i, tab);
                }
                List<Match> matches = rounds.get(shown);
                for (int i = 0; i < Math.min(21, matches.size()); i++) {
                    Match m = matches.get(i);
                    Entrant lead = m.winner != null ? m.winner : m.a != null ? m.a : m.b;
                    List<String> lore = new ArrayList<>();
                    String title;
                    if (m.bye) {
                        title = "<white>" + lead.name + " <gray>(bye)";
                        lore.add("Advances without playing");
                    } else {
                        title = (m.winner == m.a ? "<green>" : "<white>") + m.a.name + " <gray>vs " + (m.winner == m.b ? "<green>" : "<white>") + m.b.name;
                        lore.add("Seeds <white>#" + m.a.seed + " <gray>and <white>#" + m.b.seed);
                        lore.add(m.winner != null ? "<green>Winner: " + m.winner.name : m.live ? "<red>● Live now" : "<gray>Waiting");
                        if (m.live) lore.add("<yellow>▸ Click to spectate");
                    }
                    menu.button(matchSlot(i), head(lead.name, lead.id, title, lore), c -> {
                        if (m.bye || !m.live) return;
                        Player duellist = Bukkit.getPlayer(m.a.id) != null ? Bukkit.getPlayer(m.a.id) : Bukkit.getPlayer(m.b.id);
                        if (duellist != null && !p.equals(duellist)) plugin.duelExtras.watch(p, duellist);
                    });
                }
                if (staff) menu.button(53, Gui.icon(Material.BARRIER, "<red>Cancel", "Fees are refunded"), c -> { t.cancel("cancelled by staff"); reopen(p, -1); });
            }
            List<String> past = new ArrayList<>(history.isEmpty() ? List.of("<gray>No tournaments yet") : history);
            menu.set(50, Gui.icon(Material.NETHER_STAR, "<gold>Past champions", past.toArray(String[]::new)));
            menu.button(48, Gui.icon(Material.COMPASS, "<yellow>Refresh"), c -> open(p, view));
            menu.button(49, Gui.back(), c -> plugin.hub.main(p));
            plugin.gui.show(p, menu);
        });
    }

    private void reopen(Player p, int view) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> open(p, view), 5L);
    }
}
