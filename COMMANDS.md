# CheatSMPCore: commands, permissions and placeholders

## How command names work

Every command answers to `/c<name>` so nothing here can ever take a name from another plugin: `/cshop`, `/chome`, `/crtp`, `/ctpa`, `/cteam`, `/cbounty`, `/cmenu` and so on. Names that already start with c keep theirs: `/csm`, `/cheatsmp`, `/coinflip`, `/contract`, `/challenges`.

- `/rewards` and `/quests` also work without the c (the `plain-names` list in `aliases.yml`), unless another plugin already uses those names.
- **Give a command another name** in `aliases.yml`, for example `shop: [shop, store]`. Apply it with `/csm reload`.
  - A name another plugin already uses is left to that plugin. Ours stays at its `/c<name>`.
  - Write `"!shop"` to take a name over anyway.
- `/cheatsmpcore:<command>` always works for enabled modules (for example `/cheatsmpcore:shop`).
- A disabled module (`modules.yml`) frees its names.
- If you run CommandWhitelist, add the `/c...` names you want players to use.

In the lists below `<x>` is required and `[x]` is optional. Amounts accept suffixes: `5000`, `2.5k`, `1m`.

## Player commands

### Menus and stats
| Command | What it does |
|---|---|
| `/cheatsmp`, `/cmenu` | Main menu. Almost everything is reachable from here. |
| `/cstats [player]` | Stats profile. |
| `/ctop`, `/cleaderboards`, `/cleaderboard <type>` | Leaderboards. |
| `/cevents` | Events menu: status of KOTH, airdrop, boss, blood moon and contest, and a button to turn alerts on or off per event. |
| `/cevents signup <event>` | Get a reminder before that event and a title and sound when it starts (run again to turn it off). Reminder times are `signup.remind-minutes` in `events.yml`. |
| `/cpvp on` | End your new-player protection early. |
| `/csb` | Show or hide your sidebar. |
| `/cguide` | New-player tips (click one to try it). |
| `/crecap` | What happened in your last fight (a link appears after you die). |

### Money
| Command | What it does |
|---|---|
| `/cshop`, `/csell` | Server shop (prices follow demand), sell what you hold. |
| `/corder ...` | Buy orders: request items or fill other players' orders. |
| `/ctransactions` | Your recent money changes, filterable by source. |
| `/cbounty [top, list]`, `/cbounty set <player> <amount>` | Bounties. |
| `/ctrack <player>` | Point your compass at a player who has a bounty (may cost a fee, see `more.yml`). |
| `/ccontract [post, accept, cancel, abandon]` | Kill contracts, see below. |
| `/coinflip <amount>`, `accept <player>`, `cancel` | 50/50 against another player. |
| `/cjackpot`, `/cjackpot join <amount>` | Shared pot. |
| `/cplaytime` | Playtime reward track. |
| `/crewards`, `/crewards claim <id>` | Hourly, daily and weekly rewards (waits and rewards are set under `rewards.tiers` in `features.yml`). |

### Progress
| Command | What it does |
|---|---|
| `/cquests`, `/cpass`, `/cseason` | Daily, weekly and season quests, the battle pass, season standings. |
| `/ctitle [id, none]` | Wear a title you have earned. |
| `/cchallenges` | Server-wide daily and weekly goals with shared rewards. |
| `/ctournament [join, leave]` | Duel tournaments (menu with bracket and spectate). |

### Travel and social
| Command | What it does |
|---|---|
| `/chome [name]`, `/csethome [name]`, `/cdelhome <name>` | Homes. |
| `/ctpa <player>`, `/ctpaccept`, `/ctpadeny` | Teleport requests. |
| `/crtp` | Random teleport. |
| `/cduel <player> [wager] [kit]`, `accept <player>`, `watch <player>`, `leave`, `rematch`, `editkit <kit>` | Duels. |
| `/cally <player>`, `accept <player>`, `remove <player>`, `list` | Allies. |
| `/cteam create, invite, join, leave, kick, disband, sethome, home, ff, vault, bank, level, top, info` | Teams. |
| `/ctc <message>` | Team chat. |
| `/crecruit <player>` | Name the friend who invited you. |
| `/ckilleffect <effect>` | Pick a kill effect. |

### Team bank (`/cteam bank`)
`/cteam bank` opens the menu. Typed forms: `deposit <amount>`, `withdraw <amount>`, `allow <member>` (owner: switch a member's withdraw access), `history`. Rules are under `team-bank` in `features.yml`: who may deposit, who may withdraw (`owner`, `allowed` or `members`), minimum deposit, maximum balance and a withdrawal cooldown. A disbanded team's balance goes to its owner.

### Contracts (`/ccontract`)
- `post player <name> <count> <reward> [hours]` or `post mob <type> <count> <reward> [hours]`. The reward is held when you post.
- `accept <id>` takes one (one at a time), `abandon` gives it up, `cancel <id>` returns your reward if nobody has made progress.
- Hunters are paid the reward minus a tax when the count is reached. Expired contracts refund the poster. Limits are under `contracts` in `features.yml`.

### Reports and appeals
| Command | What it does |
|---|---|
| `/creport <player> <reason>` | Report a player. |
| `/creport status` | Menu of your reports: waiting, being reviewed, closed, and what staff said. |
| `/cappeal <message>` | Ask staff to look at a punishment again (one open appeal at a time). |

## Staff commands

Staff commands need the permission shown in the permissions table below. `cheatsmp.admin` grants all of them.

| Command | What it does |
|---|---|
| `/cstaff` | Staff menu: online players, reports, appeals, audit log, per-player notes and punishment templates. |
| `/cvanish`, `/cfreeze <player>` | Vanish, freeze. |
| `/cmute <player> <30m, 2h, 7d, perm> <reason>`, `/cunmute <player>` | Mutes. |
| `/cban <player> <duration or perm> <reason>`, `/cunban <player>` | Bans. |
| `/cwarn <player> <reason>`, `/chistory <player>` | Warnings and punishment history. |
| `/cnote <player> [text]`, `/cnote delete <id>` | Private staff notes (a menu for players with GUI on). |

### `/csm` (admin)
| Subcommand | What it does |
|---|---|
| `reload`, `info`, `debug` | Reload configs (not `database.yml` or save intervals), show info, toggle debug. |
| `resetstats <player>`, `lookup <player>` | Reset or inspect stats. |
| `bounty remove <player>` | Remove a bounty and refund the posters. |
| `raids <player or here>` | Raid log. |
| `zone set <name> <safe or pvp> <radius>`, `zone remove <name>`, `zone list` | Combat zones. |
| `koth set <radius>` | Set the KOTH hill where you stand. A hill must be set for KOTH to start. |
| `boss set` | Set the boss spawn point. Required for the boss event. |
| `duel a`, `duel b` | Set the two duel arena spawn points. Also needed for tournaments. |
| `event` | Status of every event, including what still needs setting up. |
| `event <start or stop> <koth, airdrop, boss, bloodmoon, contest>` | Start or stop an event. A failed start says why. |
| `setup` | Checklist of what still needs doing: economy, duel arena, KOTH hill, boss spawn, airdrop world. Problems are also logged at startup. |
| `kit save <name>`, `kit delete <name>` | Duel kits from your inventory. |
| `holo create <board>`, `holo remove <board>` | Leaderboard holograms. |
| `season end confirm` | End the season (rewards, then a fresh start). |
| `reports` | Open the report queue. `reports review <id>`, `close <id> [outcome]`, `delete <id>` also work. |
| `rollback <player>` | Saved deaths for a player. |
| `untag <player>` | Clear a combat tag. |
| `alts <player>` | Accounts that logged in from the same address (a menu). |
| `audit [text]` | Browse the audit log, newest first, optionally filtered. |
| `tx <player>` | Another player's recent money changes. |
| `econreport [hours]` | Money in and out per source and the busiest items, last 24h by default. |
| `metrics` | Players, money moved, open reports, busiest hours, recent database upgrades. |
| `config` | In-game menu for module toggles and settings. |
| `backup` | Back up the database now. |

## Permissions

| Permission | Default | Meaning |
|---|---|---|
| `cheatsmp.use` | everyone | Player commands and menus. |
| `cheatsmp.bounty.set` | everyone | Place bounties. |
| `cheatsmp.combat.bypass` | nobody | Ignore the combat tag. |
| `cheatsmp.admin` | op | Everything below. |
| `cheatsmp.admin.reload`, `.info`, `.debug` | op | The matching `/csm` subcommand. |
| `cheatsmp.admin.resetstats`, `.lookup`, `.bounty`, `.raids` | op | The matching `/csm` subcommand. |
| `cheatsmp.admin.zones` | op | `/csm zone` and `/csm duel`. |
| `cheatsmp.admin.events` | op | `/csm koth`, `boss`, `event`. |
| `cheatsmp.admin.combat` | op | `/csm untag`. |
| `cheatsmp.admin.alts` | op | `/csm alts`. |
| `cheatsmp.admin.kits`, `.holograms`, `.seasons`, `.config`, `.backup` | op | The matching `/csm` subcommand. |
| `cheatsmp.admin.reports` | op | Report queue. |
| `cheatsmp.admin.rollback` | op | `/csm rollback`. |
| `cheatsmp.admin.tx` | op | `/csm tx` and `/csm econreport`. |
| `cheatsmp.admin.audit` | op | Audit log browser. |
| `cheatsmp.admin.metrics` | op | `/csm metrics`. |
| `cheatsmp.admin.appeals` | op | Appeals queue. |
| `cheatsmp.admin.note` | op | `/cnote` and the notes menu. |
| `cheatsmp.admin.tournament` | op | Create, start and cancel tournaments. |
| `cheatsmp.admin.staffgui` | op | The staff menu and punishment templates. |
| `cheatsmp.admin.vanish`, `.freeze`, `.mute`, `.ban`, `.warn`, `.history` | op | The matching staff command (`unmute` uses `.mute`, `unban` uses `.ban`). |
| `cheatsmp.admin.alerts` | op | Receive staff alerts: farm kills, reports, appeals, very large balance changes, rapid item drops. |
| `cheatsmp.admin.exempt` | op | Cannot be punished. |

Check `plugin.yml` for the full list; it is the source of truth.

## Placeholders (PlaceholderAPI)

Identifier `cheatsmp`, for example `%cheatsmp_kills%`. They use cached data, so they are cheap to call from scoreboards and tab lists.

| Placeholder | Value |
|---|---|
| `%cheatsmp_kills%`, `_deaths%`, `_kdr%` | Kills, deaths and kill/death ratio. |
| `%cheatsmp_streak%`, `_best_streak%` | Current and best kill streak. |
| `%cheatsmp_assists%` | Assists. |
| `%cheatsmp_elo%` | Duel rating. |
| `%cheatsmp_raids%` | Raid count. |
| `%cheatsmp_bounty%` | Bounty on the player. |
| `%cheatsmp_bounties_claimed%` | Bounties the player has collected. |
| `%cheatsmp_blocks_mined%` | Blocks mined. |
| `%cheatsmp_balance%` | Money. |
| `%cheatsmp_playtime%`, `_playtime_hours%` | Playtime, and whole hours played. |
| `%cheatsmp_title%`, `_reputation%` | Chosen title, reputation title. |
| `%cheatsmp_team%`, `_team_bank%` | Team name and its bank balance (empty or 0 with no team). |
| `%cheatsmp_season%` | Current season number. |
| `%cheatsmp_in_combat%`, `_combat_tag%` | `true` or `false`, and seconds left on the tag. |

## Custom textures and menu backgrounds

`textures.yml` lets menus use textures from your server resource pack. It is empty by default, so menus look normal until you fill it in. Apply changes with `/csm reload`.

- **Icons** (`items:`): restyle any menu icon with an item model from your pack (`item-model: "mypack:menu/shop"`) or a `custom-model-data` number, and optionally swap the base item or hide the tooltip. The key is an icon id or a Material name (every menu icon of that material). Ids: `back`, `previous`, `next`, `frame.ring`, `frame.corner`, `frame.fill`, and `hub.<module>` for the main menu buttons (`hub.shop`, `hub.rewards`, `hub.contracts`, `hub.help`, `hub.staff` ...). The full list is in the file's header. An id wins over a Material entry. Avoid a `PLAYER_HEAD` entry, because player heads show skins.
- **Menu titles** (`titles:`): replace a menu's title, for example with a bitmap-font glyph that draws a full background behind the slots. Use the menu name as the key (`Shop`, `Rewards`, `Contracts`, `Community challenges`); for names that include a player or team (`Notes: Steve`) use the part before the colon. Match the background to the menu's number of rows.
- To hide the default glass border, clear `ring`, `corner` and `fill` in `menus.yml` or give the `frame.*` ids a blank, tooltip-less item model.
- Your players need the resource pack: set it in `server.properties` (or via your proxy), and use pack formats that support item models (1.21.2+) or custom model data.

## Files the plugin creates

| File | What it is |
|---|---|
| `textures.yml` | Resource-pack textures for menu icons and menu titles. |
| `features.yml` | Ledger and alerts, purchase confirmations, playtime rewards, guide, announcements, contracts, tournaments, team bank, punishment templates. |
| `challenges.yml` | Community challenge pool and rewards. |
| `events.yml`, `locations.yml` | Event timing and rewards, and the places staff set with `/csm`. |
| `aliases.yml`, `modules.yml` | Extra command names, and module on/off switches. |
| `events-state.yml` | Event timers, so they survive restarts. |
| `ip.salt` | Secret used to hash addresses for the alt checker. Do not share it. Addresses are never stored, only a one-way hash, and rows older than `alts.retention-days` are deleted. |
| `audit.log` | Staff and system actions, shown in the audit browser. |
