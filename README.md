# DuelCore

Duels and KitPvP core for a standalone Paper backend behind Velocity.

**Status:** not yet compiled or tested. Try it on a staging copy first.

## Requirements
- Paper 26.2+ and Java 25 (check with `/version`)
- Maven, to build

## Build and install
1. `mvn package`
2. Stop the server and back up `plugins/` and your worlds.
3. Copy `target/DuelCore-2.5.jar` to `plugins/`.
4. If v1 was installed, back up and delete `plugins/DuelCore/config.yml`.
5. Start the server and check the console.

## Velocity
- `config.yml`: set `lobby-server` to the lobby's name in `velocity.toml`.
- `server.properties`: `online-mode=false`
- `config/paper-global.yml`: enable `proxies.velocity`, with the proxy's forwarding secret and matching `online-mode`.
- **Firewall the backend** so only the proxy can connect.

## In game (op)
1. `/setspawn`
2. `/setffa`
3. For each arena: `/arena set <name> 1`, `/arena set <name> 2`
4. Sumo platform: `/arena tag <name> sumo`. You fall out 3 blocks below spawn 1.

Each arena holds one match at a time, so make several.

## BuildUHC
- Needs its own arena: `/arena tag <name> build`. Placed blocks are removed after each round; a server crash leaves them behind.
- Upgrading: copy `builduhc` and `build-height` from the jar's `config.yml` into yours.
- Add `inv` to CommandWhitelist. If `/inv` opens an Essentials command, use `/duelcore:inv` or alias it in `commands.yml`.
- WorldGuard must allow building in build arenas.

## Other plugins
| Plugin | Action |
|---|---|
| KitPvP | Remove (back up first; stats don't transfer) |
| CombatLog | Remove |
| EssentialsSpawn | Remove |
| Essentials | Add `kit`, `top` to `disabled-commands` |
| CommandWhitelist | Allow the player commands below |
| TAB | Disable scoreboard and below-name for this server |
| UltraCosmetics | Move menu item to slot 4; disable gadgets |
| WorldGuard | Allow PvP in FFA and arenas |
| GSit | Disable on this server |
| SlabKits | Check for overlap |
| CraftingStore, TAB, holograms | Replace KitPvP commands and placeholders |
| AuthMe | Remove only if login is handled upstream and the backend is firewalled |

## Commands
Players: `/kit /duel /rematch /leave /spawn /lobby /hub /spec /editkit /savekit /stats /top`

Admins (`duelcore.admin`): `/setspawn /setffa /arena /dcreload`

## Placeholders (needs PlaceholderAPI)
- `%duelcore_kills%`, `deaths`, `streak`, `wins`, `losses`, `playing`
- `%duelcore_elo_nodebuff%`
- `%duelcore_top_wins_1_name%`, `%duelcore_top_elo:nodebuff_1_value%`

## Kits (`config.yml`)
- Item: `MATERIAL amount [enchant:level] [potion:type]`
- Effects: `[speed:2]`
- Options: `mode` (`boxing` or `sumo`), `rounds`, `arena` (tag), `soup`

`/dcreload` applies changes. Stats, Elo and layouts are in `stats.yml`.
