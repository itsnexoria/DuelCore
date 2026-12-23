# DuelCore

Duels and KitPvP core for a standalone Paper backend behind Velocity.

**Status:** not yet compiled or tested. Try it on a staging copy first.

## Requirements
- Paper 1.21.11 and Java 21 (check with `/version`)
- Maven, to build

## Build and install
1. `mvn package`
2. Stop the server and back up `plugins/` and your worlds.
3. Copy `target/DuelCore-3.0.jar` to `plugins/`.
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
4. Tag every arena as buildable: `/arena tag <name> build`

Each arena holds one match at a time, so make several.

## Build arenas and reset
- All kits in the default config are buildable and use arenas tagged `build`, including crystal, SMP and trapper kits.
- Player-placed blocks, buckets, liquid flow, crystals and other duel entities are cleaned up at the start of every round and when a match ends.
- Arena blocks are protected from players and explosions. A server crash can leave placed blocks behind.
- `build-height` (above spawn 1) and `build-radius` (from the midpoint of the two spawns) limit where players can build.
- `duel-only: true` hides crystal/trapper-style kits from FFA. FFA kits run in adventure mode without building.
- `ffa-kits` in `config.yml` sets a curated FFA pool; leave it empty to allow every non-duel-only kit in FFA.
- WorldGuard must allow building and PvP in the arena world.
- Add `inv` to CommandWhitelist. If `/inv` opens an Essentials command, use `/duelcore:inv` or alias it in `commands.yml`.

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
- Options: `display`, `description`, `icon`, `build`, `duel-only`, `no-regen`, `mode` (`boxing`), `rounds`, `arena` (tag), `soup`
- Default kits: nodebuff, debuff, soup, archer, axe, boxing, gapple, crystal, smp, mace, breach, trident, crossbow, vanilla, iron, diamond, netherite, tank, assassin, glass, trapper, classic, combo, regen, uhc, shieldless, spear, cart, diamondpot, netheritepot, pearl, skywars, sg, sword, heroes, onlysword, sniper
- BuildUHC and Sumo kits are intentionally not included yet.
- Kits that need blocks, rails, crystals or buckets are marked `duel-only` and hidden from FFA. Additional kits can be excluded from FFA via `ffa-kits` without affecting duels.

`/dcreload` applies changes. Stats, Elo and layouts are in `stats.yml`.
