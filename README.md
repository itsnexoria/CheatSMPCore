# CheatSMPCore
Paper 1.21.11, Java 21.

## Build
Push to GitHub: Actions > build > download the `CheatSMPCore` artifact.
Or locally (Gradle 8.14): `gradle build` -> `build/libs/CheatSMPCore-1.0.0.jar`.

## Install
1. Jar into `plugins/`. Add Vault + an economy plugin (required for bounties and money), optionally PlaceholderAPI, LuckPerms, DiscordSRV.
2. Start once, edit `plugins/CheatSMPCore/*.yml`, restart. `/csm reload` applies everything except database.yml and save/refresh intervals.
3. Velocity: enable modern forwarding (needed for `block-same-ip`). Install on the SMP backend only.

## Commands
| Command | Permission |
|---|---|
| /cheatsmp, /stats [player], /leaderboard <type>, /top (/csmtop), /bounty [top/list] | cheatsmp.use |
| /bounty set <player> <amount> (target online) | cheatsmp.bounty.set |
| /csm reload, info, debug | cheatsmp.admin.<name> |
| /csm resetstats <p>, lookup <p> | cheatsmp.admin.<name> |
| /csm bounty remove <p> (refunds) | cheatsmp.admin.bounty |
| /csm raids <p or here> | cheatsmp.admin.raids |

`cheatsmp.admin` grants all admin nodes. `cheatsmp.combat.bypass` is not given to anyone by default.

If EssentialsX claims `/top`, use `/csmtop`, or add `top` to Essentials `disabled-commands` and remap in `commands.yml`.

Placeholders (online players): %cheatsmp_kills|deaths|kdr|streak|bounty|balance|playtime|reputation%

## Turning features off
Set the module to `false` in `modules.yml`, then `/csm reload`. With `raids` off, block ownership is still recorded so it stays accurate. Command names stay registered; if another plugin needs `/pvp`, `/events`, `/stats` or `/bounty`, remap it in the server's `commands.yml`.

## Zones and events
Stand at the spot: `/csm zone set spawn safe 50`, `/csm zone set arena pvp 40`, `/csm koth set 6`, `/csm boss set`. Airdrops need no setup (`events.yml`). `/csm event start koth|airdrop|boss` tests one.
Also: `/pvp on`, `/events`, `/csm zone list|remove`, `/csm untag|alts <player>`, `/csm backup`. Permissions: `cheatsmp.admin.zones|events|combat|alts|backup|alerts`.
To restore a backup: stop the server, replace `data.db` with the backup and delete `data.db-wal` and `data.db-shm`.

Newbie protection covers only players who join for the first time after install, and does not cover lava or fire placed by others.

## v3 features
- Combat: assists and top-damage credit, death recap, head drops, combat-log body, crystal/anchor/bed damage off, item cooldowns. Settings: `extras.yml`.
- Players: `/duel <p> [wager]`, `/cf`, `/jackpot [join <amt>]`, `/ally`, `/quests`, `/title`, `/season`. Allies are ignored by raid tracking.
- Staff: `/csm config`, `/csm duel a|b` (arena), `/csm koth end` (moving hill), `/csm holo create|remove <type>`, `/csm season end confirm`.
- Discord: put a webhook URL in `discord.yml`.
- Wagers are held in escrow; after a restart or crash they are refunded. Keep in-game money unbuyable: Mojang's rules forbid gambling tied to real money.
- `/title` placeholder: `%cheatsmp_title%`.

## v4 features
- `/shop`, `/sell`; `/team`, `/tc`; `/home`, `/sethome`, `/delhome`, `/tpa`, `/tpaccept`, `/tpadeny`, `/rtp`.
- `/sb`, `/killeffect`, `/track <bounty target>`, `/report <player> <reason>`; duel Elo (`/leaderboard elo`), login streaks, chat titles.
- Staff: `/vanish`, `/freeze <p>`, `/csm reports [close <id>]`, `/csm rollback <p> [number]`. Before restoring, check the original drops were not already picked up.
- Events: `bloodmoon`, `contest`. Settings: `more.yml`, `shop.yml`, `events.yml`.
- If EssentialsX provides homes, TPA, RTP, vanish or a shop, turn those modules off in `/csm config`, or remap in `commands.yml`.

## Updating
Stop the server, replace the jar, start. New settings are added to your existing `.yml` files and your values are kept. A copy of each changed file goes to `config-backups/`. Keep the `.defaults/` folder: it records what the last jar shipped, so entries you delete stay deleted. A file with a YAML error is left untouched and built-in defaults are used.

## v6 features
- `/duel <p> [wager] [kit]`, `/duel watch <p>`, `/duel leave`, `/duel rematch`. Kits: `kits.yml`.
- `/order`, `/order create <item> <amount> <price>`, `fill|claim|cancel <id>`, `mine`. Only plain items.
- `/team vault|level|top`, `/recruit <player>`. Damage numbers and hearts below names (turn off if TAB shows them).
- Shop prices move with trading (`social.yml`).

## Duels
With an arena (`/csm duel a|b`) fights are sealed, players are returned and their health restored. Without one, duels happen in place with no immunity: outside damage ends them.

## Command names
`aliases.yml` lists every name per command. Disabled modules free their names for other plugins. Apply with `/csm reload`.

## v10 features
- `/pass`: season tiers fed by quests (`pass.yml`).
- `/staff`, `/mute|ban <p> <30m|2h|7d|perm> <reason>`, `/warn`, `/unmute`, `/unban`, `/history`. Bans apply to this backend server only. Turn `moderation` off if another plugin handles it.
- `/duel editkit <kit>` arranges your kit; staff create kits with `/csm kit save <name>` from their inventory.
- `/order` opens a menu with sorting and filters; `/order search <item>`.

## Menus
`/cheatsmp` opens every feature. Running `/duel`, `/cf`, `/jackpot`, `/team`, `/ally`, `/quests`, `/title`, `/tpa`, `/home`, `/report`, `/killeffect` or `/events` alone opens its menu. Theme: `menus.yml`. The old main-menu entries in `gui.yml` are no longer used.

## Stats menus
`/leaderboards` shows the top ten and your position per stat; `/stats [player]` shows one player. Other plugins' numbers come from `leaderboards.yml` (PlaceholderAPI).

## Architecture
- `data`: single DB thread, player cache. `module`: combat, stats/streaks, bounties, raids, reputation. `gui`, `command`, `hook`.
- Tables: `players`, `bounties` (target+contributor), `kill_log` (anti-farm), `placed` (block ownership), `raid_log`.

## Known limits
- Raid ownership exists only for blocks placed after install; pistons/WorldEdit lose it. Teammates using each other's blocks look like raids.
- Container minecarts and hopper theft are not logged. Only TNT with a known source is attributed for explosions.
- A hard crash can lose up to one save interval of stats.
- Proxy commands such as /server cannot be blocked by a backend plugin; the logout punishment still applies.
- `placed` grows with every block placed. For a large server, back it up and monitor its size.

## Test before launch
Two accounts on different IPs: tag, /home blocked, combat logout, kill rewards, repeat kill, bounty set/claim/remove, restart persistence, GUI shift-click, TNT raid log.
