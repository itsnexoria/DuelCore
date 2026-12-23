You are setting up DuelCore, a Paper plugin in this folder, to replace KitPvP on a duels server behind Velocity. Read `README.md` first. The code has never been compiled or tested.

Ask me for the server directory, and whether it is a staging copy or live.

## Rules
- Back up `plugins/`, configs and worlds before changing anything.
- Don't delete files. Move removed jars to `plugins-disabled/` outside `plugins/`.
- Ask before stopping or restarting a live server, changing firewall rules or touching AuthMe.
- Never print or commit secrets (Velocity secret, Discord token, store keys, database passwords).
- Change only what setup needs. Don't guess a plugin's config keys; read its files.

## Tasks
1. Check the server's Paper and Java versions. If below Paper 1.21.11 or Java 21, stop and tell me. Set `paper.version` in `pom.xml` to match the server.
2. Run `mvn package`. Fix compile errors with minimal changes, keeping behaviour. Report each fix.
3. Review the code for bugs, especially match cleanup on quit, inventory wiping, the kit editor (item duplication) and command conflicts.
4. Install the jar and apply the "Velocity" and "Other plugins" sections of the README. Check `SlabKits` and CraftingStore for KitPvP dependencies and tell me what you find.
5. Start the server, read the log and fix DuelCore errors.
6. Give me the in-game steps and a two-player test checklist: queues, duel request, rematch, sumo, boxing, FFA kill, combat log, quit mid-duel, spectate, kit editor, right-click duel, Play Again, BuildUHC cleanup, `/inv`, `/lobby`, `/papi parse me %duelcore_wins%`.

## Done when
The build succeeds and the server starts without DuelCore errors. Say clearly what you couldn't verify.
