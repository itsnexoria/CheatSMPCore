package xyz.nexoria.cheatsmp.gui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import xyz.nexoria.cheatsmp.CheatSMPPlugin;
import xyz.nexoria.cheatsmp.data.PlayerData;
import xyz.nexoria.cheatsmp.module.Board;
import xyz.nexoria.cheatsmp.module.FunModule;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Every player-facing menu. Buttons run the normal commands, so permissions, combat rules and
 * module toggles are enforced in one place.
 */
public final class Hub {
    private final CheatSMPPlugin plugin;
    private final Gui gui;

    public Hub(CheatSMPPlugin plugin) {
        this.plugin = plugin;
        this.gui = plugin.gui;
    }

    // ---- helpers ----

    private boolean on(String module) {
        return module == null || plugin.enabled(module);
    }

    private void run(Player p, String command) {
        p.closeInventory();
        p.performCommand("cheatsmpcore:" + command);
    }

    private void type(Player p, String command, String what) {
        p.closeInventory();
        p.sendMessage(Component.text("» Click here to " + what, NamedTextColor.GOLD).clickEvent(ClickEvent.suggestCommand("/cheatsmpcore:" + command)));
    }

    private void back(Gui.Page page, Runnable to) {
        page.button(page.getInventory().getSize() - 5, Gui.back(), c -> to.run());
    }

    private static ItemStack head(String name, String... lore) {
        ItemStack stack = Gui.icon(Material.PLAYER_HEAD, "<yellow>" + name, lore);
        Player online = Bukkit.getPlayerExact(name);
        if (online != null && stack.getItemMeta() instanceof SkullMeta skull) {
            skull.setOwningPlayer(online);
            stack.setItemMeta(skull);
        }
        return stack;
    }

    // centred slots for short lists
    private static int slot(int index) {
        return 10 + index + (index / 7) * 2;
    }

    public void confirm(Player p, String what, Runnable yes, Runnable no) {
        Gui.Page page = gui.page("Are you sure?", 3);
        page.button(11, Gui.icon(Material.LIME_CONCRETE, "<green><bold>Confirm", what), c -> yes.run());
        page.button(15, Gui.icon(Material.RED_CONCRETE, "<red><bold>Cancel"), c -> no.run());
        gui.show(p, page);
    }

    private void list(Player p, String title, List<String> names, int number, String hint, Consumer<String> pick, Runnable previous) {
        Gui.Page page = gui.page(title, 6);
        int start = number * 45;
        for (int i = 0; start + i < names.size() && i < 45; i++) {
            String name = names.get(start + i);
            page.button(i, head(name, hint), c -> pick.accept(name));
        }
        if (names.isEmpty()) page.set(22, Gui.icon(Material.BARRIER, "<red>Nobody here", "Try again later."));
        if (number > 0) page.button(45, Gui.previous(), c -> list(p, title, names, number - 1, hint, pick, previous));
        if (start + 45 < names.size()) page.button(53, Gui.next(), c -> list(p, title, names, number + 1, hint, pick, previous));
        back(page, previous);
        gui.show(p, page);
    }

    private void players(Player p, String title, String hint, Predicate<Player> filter, Consumer<String> pick, Runnable previous) {
        List<String> names = Bukkit.getOnlinePlayers().stream().filter(o -> o != p && p.canSee(o) && filter.test(o))
                .map(Player::getName).sorted(String.CASE_INSENSITIVE_ORDER).toList();
        list(p, title, names, 0, hint, pick, previous);
    }

    private void amounts(Player p, String title, List<Long> values, Consumer<Long> pick, Runnable previous) {
        Gui.Page page = gui.page(title, 3);
        Material[] icons = {Material.PAPER, Material.IRON_NUGGET, Material.GOLD_NUGGET, Material.GOLD_INGOT, Material.DIAMOND, Material.EMERALD, Material.NETHER_STAR};
        for (int i = 0; i < Math.min(7, values.size()); i++) {
            long value = values.get(i);
            page.button(10 + i, Gui.icon(icons[i], "<green>$" + value, "Click to choose"), c -> pick.accept(value));
        }
        back(page, previous);
        gui.show(p, page);
    }

    /** Previous/next in the bottom corners of a page. */
    private void pager(Gui.Page page, int number, int total, int perPage, java.util.function.IntConsumer open) {
        int last = page.getInventory().getSize() - 9;
        if (number > 0) page.button(last, Gui.previous(), c -> open.accept(number - 1));
        if ((number + 1) * perPage < total) page.button(last + 8, Gui.next(), c -> open.accept(number + 1));
    }

    private List<Long> wagers() {
        return plugin.cfg("menus").getLongList("wager-presets");
    }

    // ---- hub ----

    public void main(Player p) {
        PlayerData d = plugin.data.get(p.getUniqueId());
        if (d == null) return;
        plugin.data.snapshot(p, d);
        Gui.Page page = gui.page("Main menu", 6);
        ItemStack profile = head(p.getName(), "Kills <white>" + d.kills + "  <gray>Deaths <white>" + d.deaths, "K/D <white>" + Board.KDR.format(d.kdr()),
                "Streak <white>" + d.streak + "  <gray>Best <white>" + d.bestStreak, "Money <green>$" + Board.MONEY.format(d.money),
                "Bounty on you <red>$" + Board.MONEY.format(plugin.bounties.total(p.getUniqueId())), "", "<yellow>▸ Click for full stats");
        page.button(4, profile, c -> run(p, "stats"));

        // one category per row, each centred
        row(page, 1,
                entry("duels", Material.DIAMOND_SWORD, "<red>Duels", "1v1 with wagers, kits and spectating", () -> duels(p)),
                entry("bounties", Material.GOLDEN_SWORD, "<gold>Bounties", "Put a price on someone's head", () -> bounties(p)),
                entry(null, Material.DRAGON_HEAD, "<dark_red>Events", "KOTH, airdrops, bosses and more", () -> events(p)),
                entry("tournaments", Material.TRIDENT, "<aqua>Tournaments", "Bracket duels with prizes", () -> plugin.tournamentMenu.open(p, -1)),
                entry("challenges", Material.BEACON, "<gold>Community challenges", "Server-wide goals with shared rewards", () -> plugin.challenges.open(p)),
                entry("killeffects", Material.FIREWORK_ROCKET, "<light_purple>Kill effects", "Choose what happens when you kill", () -> killEffects(p)));
        row(page, 2,
                entry("shop", Material.EMERALD, "<green>Server shop", "Buy and sell; prices follow demand", () -> run(p, "shop")),
                entry("orders", Material.CHEST, "<yellow>Buy orders", "Request items or fill others' orders", () -> run(p, "order")),
                entry("rewards", Material.ENDER_CHEST, "<green>Rewards", plugin.timedRewards.readyCount(p) > 0 ? "<yellow>" + plugin.timedRewards.readyCount(p) + " ready to claim!" : "Hourly, daily and weekly rewards", () -> plugin.timedRewards.open(p)),
                entry("contracts", Material.WRITABLE_BOOK, "<gold>Contracts", "Hire hunters or take a job", () -> plugin.contractMenu.open(p, false, 0)),
                entry("gambling", Material.SUNFLOWER, "<gold>Coinflip", "50/50 against another player", () -> coinflip(p)),
                entry("gambling", Material.GOLD_BLOCK, "<gold>Jackpot", "Bigger stake, better odds", () -> jackpot(p)));
        row(page, 3,
                entry("quests", Material.WRITABLE_BOOK, "<aqua>Quests", "Daily and weekly goals", () -> quests(p)),
                entry("battlepass", Material.EXPERIENCE_BOTTLE, "<green>Battle pass", "Season rewards from quests", () -> run(p, "pass")),
                entry("achievements", Material.NAME_TAG, "<light_purple>Titles", "Wear what you have earned", () -> titles(p)),
                entry("stats", Material.BEACON, "<aqua>Leaderboards", "Server rankings", () -> run(p, "leaderboards")),
                entry("reputation", Material.NETHER_STAR, "<light_purple>Reputation", "Your standing", () -> plugin.menus.reputation(p)),
                entry("seasons", Material.CLOCK, "<yellow>Season", "Current season and past winners", () -> run(p, "season")),
                entry("playtimerewards", Material.CAMPFIRE, "<gold>Playtime rewards", "Milestones for time on the server", () -> plugin.engagement.open(p)));
        row(page, 4,
                entry("teams", Material.SHIELD, "<aqua>Team", "Vault, home, levels and chat", () -> team(p)),
                entry("allies", Material.LEAD, "<green>Allies", "Allies are ignored by raid tracking", () -> allies(p)),
                entry("homes", Material.RED_BED, "<red>Homes", "Teleport to your homes", () -> homes(p)),
                entry("tpa", Material.ENDER_PEARL, "<dark_aqua>Teleport requests", "Visit another player", () -> tpa(p)),
                entry("rtp", Material.GRASS_BLOCK, "<green>Random teleport", "Find somewhere new", () -> run(p, "rtp")),
                entry("recruit", Material.CAKE, "<light_purple>Recruit", "Name the friend who invited you",
                        () -> players(p, "Who invited you?", "<yellow>\u25b8 Select", o -> true, n -> run(p, "recruit " + n), () -> main(p))),
                entry("scoreboard", Material.ITEM_FRAME, "<white>Sidebar", "Show or hide your sidebar", () -> run(p, "sb")));

        // bottom row: help in the middle, staff tools at the edges
        if (on("ledger")) page.button(45, Gui.id("hub.ledger", Gui.icon(Material.WRITABLE_BOOK, "<yellow>Transactions", "Your recent money changes")), c -> plugin.ledgerMenu.open(p));
        if (on("reports")) page.button(48, Gui.id("hub.myreports", Gui.icon(Material.CLOCK, "<yellow>My reports", "See what staff did about them")), c -> plugin.staffTools.myReports(p));
        if (on("reports")) page.button(47, Gui.id("hub.report", Gui.icon(Material.BELL, "<red>Report a player", "Tell staff about a problem")), c -> report(p));
        page.button(49, Gui.id("hub.help", Gui.icon(Material.BOOK, "<green>Rules and help", helpLines())), c -> p.closeInventory());
        if (p.hasPermission("cheatsmp.admin.staffgui") && on("moderation")) {
            page.button(51, Gui.id("hub.staff", Gui.icon(Material.IRON_AXE, "<red>Staff menu", "Moderate players")), c -> run(p, "staff"));
        }
        if (p.hasPermission("cheatsmp.admin.config")) {
            page.button(53, Gui.id("hub.config", Gui.icon(Material.COMPARATOR, "<gray>Server config", "Toggle modules and settings")), c -> run(p, "csm config"));
        }
        gui.show(p, page);
    }

    private String[] helpLines() {
        List<String> lines = new ArrayList<>(plugin.cfg("config").getStringList("rules"));
        lines.add("");
        lines.add("/cheatsmp opens this menu");
        return lines.toArray(String[]::new);
    }

    private record Entry(String module, Material material, String name, String about, Runnable open) {}

    // slots used inside the seven-wide middle of a row, mirrored so a gap never leaves one side bare
    private static final int[][] SPREAD = {{}, {3}, {2, 4}, {2, 3, 4}, {1, 2, 4, 5}, {1, 2, 3, 4, 5}, {0, 1, 2, 4, 5, 6}, {0, 1, 2, 3, 4, 5, 6}};

    private static Entry entry(String module, Material material, String name, String about, Runnable open) {
        return new Entry(module, material, name, about, open);
    }

    private void row(Gui.Page page, int row, Entry... entries) {
        List<Entry> shown = Arrays.stream(entries).filter(e -> on(e.module())).toList();
        int[] at = SPREAD[Math.min(shown.size(), 7)];
        for (int i = 0; i < at.length; i++) {
            Entry e = shown.get(i);
            page.button(row * 9 + 1 + at[i], Gui.id("hub." + (e.module() == null ? "events" : e.module()), Gui.icon(e.material(), e.name(), e.about(), "", "<yellow>\u25b8 Click to open")), c -> e.open().run());
        }
    }

    // ---- combat ----

    public void duels(Player p) {
        Gui.Page page = gui.page("Duels", 3);
        page.button(10, Gui.icon(Material.DIAMOND_SWORD, "<red>Challenge a player", "Pick a player, wager and kit"),
                c -> players(p, "Choose opponent", "<yellow>▸ Challenge", o -> !plugin.duels.inDuel(o), n -> amounts(p, "Wager", wagers(), w -> kit(p, n, w), () -> duels(p)), () -> duels(p)));
        page.button(11, Gui.icon(Material.TOTEM_OF_UNDYING, "<green>Accept a challenge", "Choose who challenged you"),
                c -> players(p, "Accept from", "<yellow>▸ Accept", o -> true, n -> run(p, "duel accept " + n), () -> duels(p)));
        page.button(12, Gui.icon(Material.CLOCK, "<yellow>Rematch", "Within a minute of your last duel"), c -> run(p, "duel rematch"));
        if (on("spectate")) {
            page.button(13, Gui.icon(Material.SPYGLASS, "<aqua>Spectate", "Arena duels only"),
                    c -> players(p, "Watch", "<yellow>▸ Watch", plugin.duels::inArena, n -> run(p, "duel watch " + n), () -> duels(p)));
            page.button(14, Gui.icon(Material.OAK_DOOR, "<gray>Stop spectating"), c -> run(p, "duel leave"));
        }
        int slot = 16;
        if (!plugin.duelExtras.kits().isEmpty()) page.button(slot, Gui.icon(Material.ANVIL, "<gold>Kit editor", "Arrange a kit your way"), c -> editKit(p));
        back(page, () -> main(p));
        gui.show(p, page);
    }

    private void kit(Player p, String opponent, long wager) {
        Gui.Page page = gui.page("Choose kit", 3);
        page.button(10, Gui.icon(Material.ARMOR_STAND, "<white>Own gear", "Fight with your inventory"), c -> run(p, "duel " + opponent + " " + wager));
        int slot = 11;
        for (String kit : plugin.duelExtras.kits()) {
            if (slot > 16) break;
            page.button(slot++, Gui.icon(Material.IRON_CHESTPLATE, "<gold>" + kit, "Your real items are kept safe"), c -> run(p, "duel " + opponent + " " + wager + " " + kit));
        }
        back(page, () -> duels(p));
        gui.show(p, page);
    }

    public void editKit(Player p) {
        Gui.Page page = gui.page("Kit editor", 3);
        int slot = 10;
        for (String kit : plugin.duelExtras.kits()) {
            if (slot > 16) break;
            page.button(slot++, Gui.icon(Material.IRON_CHESTPLATE, "<gold>" + kit, "<yellow>▸ Edit layout"), c -> run(p, "duel editkit " + kit));
        }
        back(page, () -> duels(p));
        gui.show(p, page);
    }

    private void bounties(Player p) {
        Gui.Page page = gui.page("Bounties", 3);
        page.button(11, Gui.icon(Material.PLAYER_HEAD, "<gold>Active bounties", "See who is wanted"), c -> plugin.menus.bounties(p, 0));
        page.button(13, Gui.icon(Material.GOLD_INGOT, "<red>Place a bounty", "Pick a target and amount"), c -> {
            double min = plugin.cfg("bounties").getDouble("minimum"), max = plugin.cfg("bounties").getDouble("maximum");
            List<Long> values = new ArrayList<>();
            for (long v = (long) min; v <= max && values.size() < 6; v *= 5) values.add(Math.max(1, v));
            players(p, "Choose target", "<yellow>▸ Select", o -> true,
                    n -> amounts(p, "Bounty", values, v -> run(p, "bounty set " + n + " " + v), () -> bounties(p)), () -> bounties(p));
        });
        page.button(15, Gui.icon(Material.COMPASS, "<aqua>Track a target", "Rough direction, costs a fee"),
                c -> players(p, "Track", "<yellow>▸ Track", o -> plugin.bounties.total(o.getUniqueId()) > 0, n -> run(p, "track " + n), () -> bounties(p)));
        back(page, () -> main(p));
        gui.show(p, page);
    }

    public void killEffects(Player p) {
        Gui.Page page = gui.page("Kill effects", 3);
        Material[] icons = {Material.BARRIER, Material.LIGHTNING_ROD, Material.BLAZE_POWDER, Material.POPPY, Material.TOTEM_OF_UNDYING};
        for (int i = 0; i < FunModule.EFFECTS.size(); i++) {
            String effect = FunModule.EFFECTS.get(i);
            page.button(11 + i, Gui.icon(icons[i], "<light_purple>" + effect, "<yellow>▸ Select"), c -> run(p, "killeffect " + effect));
        }
        back(page, () -> main(p));
        gui.show(p, page);
    }

    public void events(Player p) {
        Gui.Page page = gui.page("Events", 3);
        boolean staff = p.hasPermission("cheatsmp.admin.events");
        int slot = 10;
        for (var e : plugin.events.views()) {
            Material icon = switch (e.id()) {
                case "koth" -> Material.GOLDEN_HELMET;
                case "airdrop" -> Material.CHEST;
                case "boss" -> Material.WITHER_SKELETON_SKULL;
                case "bloodmoon" -> Material.REDSTONE_BLOCK;
                default -> Material.IRON_PICKAXE;
            };
            boolean alerts = plugin.events.signups(p).contains(e.id());
            page.button(slot++, Gui.icon(icon, "<gold>" + e.id(), "Status: <white>" + e.status(),
                    "Alerts: " + (alerts ? "<green>on" : "<gray>off"),
                    staff && e.problem() != null ? "<red>" + e.problem() : "",
                    staff ? "<yellow>Left: start  <red>Right: stop  <aqua>Shift: alerts" : "<yellow>Click to turn alerts on or off"), c -> {
                if (staff && !c.isShiftClick()) {
                    run(p, "csm event " + (c.isRightClick() ? "stop " : "start ") + e.id());
                } else {
                    plugin.events.toggleSignup(p, e.id());
                    Bukkit.getScheduler().runTaskLater(plugin, () -> events(p), 3L);
                }
            });
        }
        back(page, () -> main(p));
        gui.show(p, page);
    }

    // ---- economy ----

    public void coinflip(Player p) {
        coinflip(p, 0);
    }

    private void coinflip(Player p, int number) {
        Gui.Page page = gui.page("Coinflip", 6);
        var offers = new ArrayList<>(plugin.gamble.offers());
        for (int i = 0; i < 36 && number * 36 + i < offers.size(); i++) {
            var offer = offers.get(number * 36 + i);
            boolean own = offer.uuid().equals(p.getUniqueId());
            page.button(i, head(offer.name(), "Stake <green>$" + Board.MONEY.format(offer.amount()), own ? "<red>▸ Click to cancel" : "<yellow>▸ Click to accept"),
                    c -> run(p, own ? "coinflip cancel" : "coinflip accept " + offer.name()));
        }
        if (offers.isEmpty()) page.set(13, Gui.icon(Material.BARRIER, "<gray>No open coinflips", "Create one below."));
        page.button(40, Gui.icon(Material.SUNFLOWER, "<gold>Create a coinflip", "Choose your stake"),
                c -> amounts(p, "Stake", wagers().stream().filter(v -> v >= plugin.cfg("extras").getDouble("gambling.minimum")).toList(),
                        v -> run(p, "coinflip " + v), () -> coinflip(p, number)));
        pager(page, number, offers.size(), 36, n -> coinflip(p, n));
        back(page, () -> main(p));
        gui.show(p, page);
    }

    public void jackpot(Player p) {
        Gui.Page page = gui.page("Jackpot", 3);
        page.set(11, Gui.icon(Material.GOLD_BLOCK, "<gold>Pot: $" + Board.MONEY.format(plugin.gamble.potTotal()),
                "Entries: <white>" + plugin.gamble.entries(), "Draw in <white>" + plugin.gamble.minutesLeft() + "m"));
        page.button(15, Gui.icon(Material.EMERALD, "<green>Enter", "Your odds match your share of the pot"),
                c -> amounts(p, "Stake", wagers().stream().filter(v -> v >= plugin.cfg("extras").getDouble("gambling.minimum")).toList(),
                        v -> run(p, "jackpot join " + v), () -> jackpot(p)));
        back(page, () -> main(p));
        gui.show(p, page);
    }

    // ---- progression ----

    public void quests(Player p) {
        Gui.Page page = gui.page("Quests", 5);
        int daily = 10, weekly = 19, season = 28;
        for (var q : plugin.quests.views(p)) {
            boolean isDaily = q.period().equals("daily"), isWeekly = q.period().equals("weekly"), done = q.progress() >= q.goal();
            int slot = isDaily ? daily++ : isWeekly ? weekly++ : season++;
            if (slot > (isDaily ? 16 : isWeekly ? 25 : 34)) continue;
            page.set(slot, Gui.icon(done ? Material.LIME_DYE : isDaily ? Material.PAPER : isWeekly ? Material.BOOK : Material.NETHER_STAR, (done ? "<green>" : "<aqua>") + q.name(),
                    (isDaily ? "Daily" : isWeekly ? "Weekly" : "Season") + " quest", Gui.bar(q.progress(), q.goal()), "<white>" + q.progress() + " / " + q.goal(),
                    "Reward <green>$" + Board.MONEY.format(q.money()), done ? "<green>✔ Complete" : ""));
        }
        back(page, () -> main(p));
        gui.show(p, page);
    }

    public void titles(Player p) {
        titles(p, 0);
    }

    private void titles(Player p, int number) {
        Gui.Page page = gui.page("Titles", 4);
        List<String> unlocked = plugin.achievements.unlocked(p);
        var cfg = plugin.cfg("achievements");
        List<String> ids = new ArrayList<>(cfg.getKeys(false));
        for (int i = 0; i < 14 && number * 14 + i < ids.size(); i++) {
            String id = ids.get(number * 14 + i);
            boolean has = unlocked.contains(id);
            page.button(slot(i), Gui.icon(has ? Material.NAME_TAG : Material.GRAY_DYE, cfg.getString(id + ".title", id),
                    "Need " + cfg.getLong(id + ".value") + " " + cfg.getString(id + ".stat"), has ? "<yellow>▸ Click to wear" : "<red>Locked"),
                    c -> { if (has) run(p, "title " + id); });
        }
        page.button(29, Gui.icon(Material.BARRIER, "<red>Remove title"), c -> run(p, "title none"));
        pager(page, number, ids.size(), 14, n -> titles(p, n));
        back(page, () -> main(p));
        gui.show(p, page);
    }

    // ---- social ----

    public void team(Player p) {
        Gui.Page page = gui.page("Team", 4);
        String name = plugin.teams.of(p.getUniqueId());
        if (name == null) {
            page.button(11, Gui.icon(Material.SHIELD, "<green>Create a team", "You will type the name in chat"), c -> type(p, "team create ", "name your team"));
            page.button(13, Gui.icon(Material.PAPER, "<aqua>Join a team", "Needs an invite"), c -> {
                List<String> invites = plugin.teams.invites(p.getUniqueId());
                Gui.Page choose = gui.page("Invites", 3);
                for (int i = 0; i < Math.min(7, invites.size()); i++) {
                    String team = invites.get(i);
                    choose.button(10 + i, Gui.icon(Material.SHIELD, "<aqua>" + team, "<yellow>▸ Join"), x -> run(p, "team join " + team));
                }
                if (invites.isEmpty()) choose.set(13, Gui.icon(Material.BARRIER, "<gray>No invites"));
                back(choose, () -> team(p));
                gui.show(p, choose);
            });
            page.button(15, Gui.icon(Material.BEACON, "<gold>Top teams"), c -> run(p, "team top"));
        } else {
            boolean owner = plugin.teams.isOwner(p.getUniqueId());
            page.set(4, Gui.icon(Material.SHIELD, "<aqua><bold>" + name, "Members: <white>" + plugin.teams.memberNames(name).size()));
            page.button(10, Gui.icon(Material.ENDER_CHEST, "<light_purple>Vault", "Grows with team level"), c -> run(p, "team vault"));
            page.button(11, Gui.icon(Material.EXPERIENCE_BOTTLE, "<green>Level and XP"), c -> run(p, "team level"));
            page.button(12, Gui.icon(Material.RED_BED, "<red>Team home", owner ? "<yellow>Left: go  <red>Right: set here" : "<yellow>▸ Teleport"),
                    c -> run(p, owner && c.isRightClick() ? "team sethome" : "team home"));
            page.button(13, Gui.icon(Material.WRITABLE_BOOK, "<yellow>Team chat", "Or use /ctc"), c -> type(p, "tc ", "send a team message"));
            page.button(14, Gui.icon(Material.BEACON, "<gold>Top teams"), c -> run(p, "team top"));
            if (on("teambank")) page.button(15, Gui.icon(Material.GOLD_INGOT, "<gold>Team bank", "Shared money for the team"), c -> plugin.teamBankMenu.open(p));
            if (owner) {
                page.button(19, Gui.icon(Material.PLAYER_HEAD, "<green>Invite"),
                        c -> players(p, "Invite", "<yellow>▸ Invite", o -> plugin.teams.of(o.getUniqueId()) == null, n -> run(p, "team invite " + n), () -> team(p)));
                page.button(20, Gui.icon(Material.LEATHER_BOOTS, "<red>Kick"), c -> list(p, "Kick member",
                        plugin.teams.memberNames(name).stream().filter(n -> !n.equals(p.getName())).toList(), 0, "<red>▸ Kick",
                        n -> confirm(p, "Kick " + n, () -> run(p, "team kick " + n), () -> team(p)), () -> team(p)));
                page.button(21, Gui.icon(Material.FLINT_AND_STEEL, "<gold>Friendly fire", "Click to toggle"), c -> run(p, "team ff"));
                page.button(25, Gui.icon(Material.TNT, "<dark_red>Disband", "The vault must be empty"),
                        c -> confirm(p, "Delete team " + name, () -> run(p, "team disband"), () -> team(p)));
            } else {
                page.button(25, Gui.icon(Material.OAK_DOOR, "<red>Leave team"), c -> confirm(p, "Leave " + name, () -> run(p, "team leave"), () -> team(p)));
            }
        }
        back(page, () -> main(p));
        gui.show(p, page);
    }

    public void allies(Player p) {
        allies(p, 0);
    }

    private void allies(Player p, int number) {
        Gui.Page page = gui.page("Allies", 4);
        List<String> names = new ArrayList<>(plugin.allies.names(p));
        for (int i = 0; i < 14 && number * 14 + i < names.size(); i++) {
            String name = names.get(number * 14 + i);
            page.button(slot(i), head(name, "<red>▸ Click to remove"), c -> confirm(p, "Remove " + name, () -> run(p, "ally remove " + name), () -> allies(p, number)));
        }
        page.button(29, Gui.icon(Material.LEAD, "<green>Send request"), c -> players(p, "Ally with", "<yellow>▸ Request", o -> true, n -> run(p, "ally " + n), () -> allies(p, number)));
        page.button(33, Gui.icon(Material.PAPER, "<aqua>Accept request"), c -> players(p, "Accept from", "<yellow>▸ Accept", o -> true, n -> run(p, "ally accept " + n), () -> allies(p, number)));
        pager(page, number, names.size(), 14, n -> allies(p, n));
        back(page, () -> main(p));
        gui.show(p, page);
    }

    public void homes(Player p) {
        homes(p, 0);
    }

    private void homes(Player p, int number) {
        Gui.Page page = gui.page("Homes", 4);
        List<String> homes = plugin.travel.homeNames(p);
        for (int i = 0; i < 14 && number * 14 + i < homes.size(); i++) {
            String home = homes.get(number * 14 + i);
            page.button(slot(i), Gui.icon(Material.RED_BED, "<red>" + home, "<yellow>Left: teleport", "<red>Right: delete"), c -> {
                if (c.isRightClick()) confirm(p, "Delete " + home, () -> run(p, "delhome " + home), () -> homes(p, number));
                else run(p, "home " + home);
            });
        }
        int max = plugin.cfg("more").getInt("travel.max-homes");
        if (homes.size() < max) {
            int n = 1;
            String next = "home";
            while (homes.contains(next)) next = "home" + ++n;
            String name = next;
            page.button(29, Gui.icon(Material.LIME_DYE, "<green>Set home here", "Saves as <white>" + name, homes.size() + " / " + max + " used"), c -> run(p, "sethome " + name));
        }
        pager(page, number, homes.size(), 14, n -> homes(p, n));
        back(page, () -> main(p));
        gui.show(p, page);
    }

    public void tpa(Player p) {
        Gui.Page page = gui.page("Teleport requests", 3);
        page.button(11, Gui.icon(Material.ENDER_PEARL, "<aqua>Send a request"), c -> players(p, "Teleport to", "<yellow>▸ Request", o -> true, n -> run(p, "tpa " + n), () -> tpa(p)));
        page.button(13, Gui.icon(Material.LIME_DYE, "<green>Accept request"), c -> run(p, "tpaccept"));
        page.button(15, Gui.icon(Material.RED_DYE, "<red>Deny request"), c -> run(p, "tpadeny"));
        back(page, () -> main(p));
        gui.show(p, page);
    }

    public void report(Player p) {
        players(p, "Report who?", "<red>▸ Report", o -> true, n -> {
            Gui.Page page = gui.page("Reason", 3);
            List<String> reasons = plugin.cfg("menus").getStringList("report-reasons");
            for (int i = 0; i < Math.min(7, reasons.size()); i++) {
                String reason = reasons.get(i);
                page.button(10 + i, Gui.icon(Material.PAPER, "<yellow>" + reason), c -> run(p, "report " + n + " " + reason));
            }
            back(page, () -> report(p));
            gui.show(p, page);
        }, () -> main(p));
    }
}
