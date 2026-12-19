package xyz.nexoria.cheatsmp;

import org.bukkit.Bukkit;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import xyz.nexoria.cheatsmp.util.ConfigUpdater;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;
import xyz.nexoria.cheatsmp.command.Commands;
import xyz.nexoria.cheatsmp.data.Database;
import xyz.nexoria.cheatsmp.data.DataManager;
import xyz.nexoria.cheatsmp.gui.ConfigMenu;
import xyz.nexoria.cheatsmp.gui.ContractMenu;
import xyz.nexoria.cheatsmp.gui.Gui;
import xyz.nexoria.cheatsmp.gui.Hub;
import xyz.nexoria.cheatsmp.gui.LedgerMenu;
import xyz.nexoria.cheatsmp.gui.StatsMenus;
import xyz.nexoria.cheatsmp.gui.KitEditor;
import xyz.nexoria.cheatsmp.gui.OrderMenu;
import xyz.nexoria.cheatsmp.gui.StaffMenu;
import xyz.nexoria.cheatsmp.gui.StaffTools;
import xyz.nexoria.cheatsmp.gui.TeamBankMenu;
import xyz.nexoria.cheatsmp.gui.TournamentMenu;
import xyz.nexoria.cheatsmp.command.ModCommands;
import xyz.nexoria.cheatsmp.gui.Menus;
import xyz.nexoria.cheatsmp.command.PlayerCommands;
import xyz.nexoria.cheatsmp.command.CommandNames;
import xyz.nexoria.cheatsmp.command.ExtraCommands;
import xyz.nexoria.cheatsmp.hook.Hooks;
import xyz.nexoria.cheatsmp.module.*;
import xyz.nexoria.cheatsmp.module.event.EventModule;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.*;
import java.util.logging.Level;

public final class CheatSMPPlugin extends JavaPlugin {
    private static final String[] FILES = {"config", "combat", "bounties", "killstreaks", "reputation", "messages", "gui", "database",
            "modules", "locations", "protection", "zones", "events",
            "extras", "quests", "achievements", "discord", "more", "shop", "social", "kits", "aliases", "pass", "menus", "leaderboards", "features", "challenges", "textures"};
    private final Map<String, YamlConfiguration> configs = new HashMap<>();
    private final Set<String> broken = new HashSet<>();

    public Database db;
    public DataManager data;
    public Hooks hooks;
    public CombatModule combat;
    public BountyModule bounties;
    public StatsModule stats;
    public RaidModule raids;
    public Menus menus;
    public Gui gui;
    public Hub hub;
    public Rankings rankings;
    public StatsMenus statsMenus;
    public BattlePass pass;
    public Moderation moderation;
    public StaffMenu staffMenu;
    public StaffTools staffTools;
    public KitEditor kitEditor;
    public OrderMenu orderMenu;
    public DuelExtras duelExtras;
    public IndicatorModule indicators;
    public OrderModule orders;
    public TeamPerks teamPerks;
    public RecruitModule recruits;
    public StaffModule staff;
    public TeamModule teams;
    public TravelModule travel;
    public ShopModule shop;
    public FunModule fun;
    public ConfigMenu configMenu;
    public Wallet wallet;
    public DuelModule duels;
    public GambleModule gamble;
    public AllyModule allies;
    public QuestModule quests;
    public AchievementModule achievements;
    public SeasonModule seasons;
    public CombatLogModule combatLog;
    public ExtrasModule extras;
    public LimitModule limits;
    public HologramModule holograms;
    public ProtectionModule protection;
    public ZoneModule zones;
    public EventModule events;
    public Ledger ledger;
    public StaffNotes notes;
    public Engagement engagement;
    public ContractModule contracts;
    public ContractMenu contractMenu;
    public Challenges challenges;
    public Tournaments tournaments;
    public SetupCheck setup;
    public TimedRewards timedRewards;
    public TeamBank teamBank;
    public TeamBankMenu teamBankMenu;
    public TournamentMenu tournamentMenu;
    public IpLog ipLog;
    public Recap recap;
    public Appeals appeals;
    public Metrics metrics;
    public LedgerMenu ledgerMenu;

    @Override
    public void onEnable() {
        loadConfigs();
        try {
            db = new Database(this);
            data = new DataManager(this);
            bounties = new BountyModule(this);
            raids = new RaidModule(this);
            stats = new StatsModule(this);
            combat = new CombatModule(this);
            hooks = new Hooks(this);
            menus = new Menus(this);
            gui = new Gui(this);
            hub = new Hub(this);
            rankings = new Rankings(this);
            statsMenus = new StatsMenus(this);
            protection = new ProtectionModule(this);
            zones = new ZoneModule(this);
            events = new EventModule(this);
            staff = new StaffModule(this);
            teams = new TeamModule(this);
            travel = new TravelModule(this);
            shop = new ShopModule(this);
            fun = new FunModule(this);
            duelExtras = new DuelExtras(this);
            indicators = new IndicatorModule(this);
            orders = new OrderModule(this);
            teamPerks = new TeamPerks(this);
            recruits = new RecruitModule(this);
            pass = new BattlePass(this);
            moderation = new Moderation(this);
            staffMenu = new StaffMenu(this);
            staffTools = new StaffTools(this);
            kitEditor = new KitEditor(this);
            orderMenu = new OrderMenu(this);
            configMenu = new ConfigMenu(this);
            wallet = new Wallet(this);
            duels = new DuelModule(this);
            gamble = new GambleModule(this);
            allies = new AllyModule(this);
            quests = new QuestModule(this);
            achievements = new AchievementModule(this);
            seasons = new SeasonModule(this);
            combatLog = new CombatLogModule(this);
            extras = new ExtrasModule(this);
            limits = new LimitModule(this);
            holograms = new HologramModule(this);
            ledger = new Ledger(this);
            ledgerMenu = new LedgerMenu(this);
            notes = new StaffNotes(this);
            engagement = new Engagement(this);
            contracts = new ContractModule(this);
            contractMenu = new ContractMenu(this);
            challenges = new Challenges(this);
            tournaments = new Tournaments(this);
            setup = new SetupCheck(this);
            Bukkit.getScheduler().runTaskLater(this, setup::logProblems, 100L);
            timedRewards = new TimedRewards(this);
            teamBank = new TeamBank(this);
            teamBankMenu = new TeamBankMenu(this);
            tournamentMenu = new TournamentMenu(this);
            ipLog = new IpLog(this);
            recap = new Recap(this);
            appeals = new Appeals(this);
            metrics = new Metrics(this);
            bounties.load();
            stats.loadRecentKills();
            data.loadOnline();
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Startup failed, disabling", e);
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        for (Listener l : new Listener[]{data, combat, stats, raids, menus, protection, zones,
                configMenu, duels, combatLog, extras, limits,
                staff, teams, travel, shop, fun, ledger, engagement, ipLog, recap, metrics, challenges, timedRewards,
                duelExtras, indicators, teamPerks,
                pass, moderation, staffMenu, kitEditor, orderMenu, gui}) {
            Bukkit.getPluginManager().registerEvents(l, this);
        }
        Commands commands = new Commands(this);
        for (String name : new String[]{"cheatsmp", "menu", "bounty", "stats", "leaderboard", "leaderboards", "top", "csm", "pvp", "events"}) {
            var command = getCommand(name);
            command.setExecutor(commands);
            command.setTabCompleter(commands);
        }
        Bukkit.getScheduler().runTaskTimer(this, combat::tick, 10L, 10L);
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            try {
                zones.tick();
            } catch (RuntimeException e) {
                getLogger().log(java.util.logging.Level.SEVERE, "Zone tick failed", e);
            }
            events.tick();
        }, 20L, 20L);
        PlayerCommands playerCommands = new PlayerCommands(this);
        for (String name : PlayerCommands.NAMES) {
            getCommand(name).setExecutor(playerCommands);
            getCommand(name).setTabCompleter(playerCommands);
        }
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            duels.tick();
            combatLog.tick();
            limits.tick();
            if (enabled("gambling")) gamble.tick();
        }, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, () -> { achievements.check(); holograms.refresh(); }, 100L, 200L);
        ExtraCommands extraCommands = new ExtraCommands(this);
        for (String name : ExtraCommands.NAMES) {
            getCommand(name).setExecutor(extraCommands);
            getCommand(name).setTabCompleter(extraCommands);
        }
        Bukkit.getScheduler().runTaskTimer(this, travel::tick, 10L, 10L);
        Bukkit.getScheduler().runTaskTimer(this, fun::tick, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, () -> { duelExtras.tick(); indicators.tick(); }, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, () -> { shop.recover(); shop.save(); recruits.tick(); engagement.tickMinute(); metrics.tickMinute(); contracts.tickMinute(); challenges.tickMinute(); tournaments.tickMinute(); timedRewards.tickMinute(); events.tickMinute(); events.save(); teamPerks.flush(); rankings.snapshotAll(); }, 1200L, 1200L);
        ModCommands modCommands = new ModCommands(this);
        for (String name : ModCommands.NAMES) {
            getCommand(name).setExecutor(modCommands);
            getCommand(name).setTabCompleter(modCommands);
        }
        // one tick later, when every other plugin has registered its commands
        Bukkit.getScheduler().runTask(this, () -> CommandNames.apply(this));
        db.backup();
        long backup = Math.max(1, cfg("config").getLong("backup-interval-hours", 6)) * 72_000L;
        Bukkit.getScheduler().runTaskTimer(this, () -> { db.backup(); }, backup, backup);
        long save = Math.max(30, cfg("config").getLong("save-interval-seconds")) * 20L;
        Bukkit.getScheduler().runTaskTimer(this, data::saveAll, save, save);
        long refresh = Math.max(10, cfg("config").getLong("leaderboard-refresh-seconds")) * 20L;
        Bukkit.getScheduler().runTaskTimer(this, stats::refreshLeaderboards, 1L, refresh);
    }

    @Override
    public void onDisable() {
        Bukkit.getScheduler().cancelTasks(this);
        if (menus != null) menus.closeAll();
        if (gui != null) gui.closeAll();
        if (events != null) events.stopAll();
        if (duels != null) duels.stopAll();
        if (duelExtras != null) duelExtras.stopAll();
        if (teamPerks != null) teamPerks.closeAll();
        if (shop != null) shop.save();
        if (indicators != null) indicators.stopAll();
        if (combatLog != null) combatLog.stopAll();
        if (holograms != null) holograms.stopAll();
        if (fun != null) fun.stopAll();
        if (tournaments != null) tournaments.shutdown();
        if (challenges != null) challenges.flush();
        if (data != null) data.saveAll();
        if (db != null) db.close();
        if (hooks != null) hooks.close();
    }

    public void loadConfigs() {
        broken.clear();
        for (String name : FILES) configs.put(name, loadConfig(name));
    }

    private YamlConfiguration loadConfig(String name) {
        File file = new File(getDataFolder(), name + ".yml");
        boolean fresh = !file.exists();
        if (fresh) saveResource(name + ".yml", false);
        byte[] shipped;
        try (InputStream in = Objects.requireNonNull(getResource(name + ".yml"))) {
            shipped = in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(new StringReader(new String(shipped, StandardCharsets.UTF_8)));
        YamlConfiguration user = new YamlConfiguration();
        try {
            user.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            // never rewrite a file we could not read
            getLogger().severe(name + ".yml is invalid, using built-in defaults until it is fixed: " + e.getMessage());
            broken.add(name);
            return name.equals("locations") ? new YamlConfiguration() : bundled;
        }
        if (name.equals("locations")) return user; // written by the plugin, nothing to merge

        File record = new File(getDataFolder(), ".defaults/" + name + ".yml");
        try {
            if (!fresh) {
                YamlConfiguration previous = record.exists() ? YamlConfiguration.loadConfiguration(record) : null;
                int added = ConfigUpdater.merge(name, user, bundled, previous);
                if (added > 0) {
                    File backup = new File(getDataFolder(), "config-backups/" + name + "-" + System.currentTimeMillis() + ".yml");
                    Files.createDirectories(backup.getParentFile().toPath());
                    Files.copy(file.toPath(), backup.toPath());
                    user.save(file);
                    getLogger().info("Added " + added + " new setting(s) to " + name + ".yml");
                }
            }
            Files.createDirectories(record.getParentFile().toPath());
            Files.write(record.toPath(), shipped);
        } catch (IOException e) {
            getLogger().log(Level.WARNING, "Could not update " + name + ".yml", e);
        }
        // message text still falls back to the jar if a key was removed
        if (name.equals("messages") || name.equals("gui")) user.setDefaults(bundled);
        return user;
    }

    /** Saves in-game edits, unless the file on disk is invalid. */
    public void saveConfigFile(String name) {
        if (broken.contains(name)) {
            getLogger().warning("Not saving " + name + ".yml until it is fixed");
            return;
        }
        try {
            cfg(name).save(new File(getDataFolder(), name + ".yml"));
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Could not save " + name + ".yml", e);
        }
    }

    public void saveLocations() {
        saveConfigFile("locations");
    }

    public boolean enabled(String module) {
        return cfg("modules").getBoolean(module, true);
    }

    /** Appends to audit.log on the database thread. */
    public void audit(String line) {
        String entry = Instant.now() + " " + line + System.lineSeparator();
        db.call(c -> {
            try {
                Files.writeString(new File(getDataFolder(), "audit.log").toPath(), entry, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                getLogger().log(Level.WARNING, "Audit write failed", e);
            }
            return null;
        });
    }

    public YamlConfiguration cfg(String name) {
        return configs.get(name);
    }

    public void debug(String message) {
        if (cfg("config").getBoolean("debug")) getLogger().info("[debug] " + message);
    }
}
