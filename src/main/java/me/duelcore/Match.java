package me.duelcore;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;

import java.util.*;

/** Queues, duel requests, matches and spectators. */
class Match {
    static class Duel {
        Player a, b;
        String arena, kit;
        boolean ranked;
        int countdown, round, winsA, winsB, hitsA, hitsB;
        double floorY;
        long started = System.currentTimeMillis();
        final Map<Block, BlockData> changed = new LinkedHashMap<>();
        final Set<UUID> spectators = new HashSet<>();
        Player other(Player p) { return p.equals(a) ? b : a; }
        int hits(Player p) { return p.equals(a) ? hitsA : hitsB; }
        int wins(Player p) { return p.equals(a) ? winsA : winsB; }
    }
    record Snapshot(String name, ItemStack[] items, double health, int hits) {}
    final Map<String, Snapshot> snapshots = new HashMap<>();    // lowercase name
    record Queued(String kit, boolean ranked, long since) {}
    private record Request(String kit, long expires) {}

    private final Core core;
    private final Map<UUID, Duel> duels = new HashMap<>();
    private final Map<UUID, Duel> watching = new HashMap<>();
    final Map<UUID, Queued> queue = new LinkedHashMap<>();
    private final Map<UUID, Map<UUID, Request>> requests = new HashMap<>(); // target -> sender
    private final Map<UUID, UUID> lastOpponent = new HashMap<>();
    private final Map<UUID, String> lastKit = new HashMap<>();
    final Map<UUID, Queued> again = new HashMap<>();            // last queued match

    Match(Core core) { this.core = core; }

    boolean inDuel(Player p) { return duels.containsKey(p.getUniqueId()); }
    boolean spectating(Player p) { return watching.containsKey(p.getUniqueId()); }
    Duel duel(Player p) { return duels.get(p.getUniqueId()); }
    String kit(Player p) { return duel(p).kit; }
    int playing() { return duels.size(); }

    Set<Duel> active() { return new HashSet<>(duels.values()); }

    /** Horizontal centre of an arena, used for build limits and entity cleanup. */
    Location arenaCenter(String arena) {
        Location one = core.getConfig().getLocation("arenas." + arena + ".1");
        if (one == null || one.getWorld() == null) return null;
        Location two = core.getConfig().getLocation("arenas." + arena + ".2");
        double x = one.getX(), z = one.getZ();
        if (two != null && one.getWorld().equals(two.getWorld())) {
            x = (x + two.getX()) / 2;
            z = (z + two.getZ()) / 2;
        }
        return new Location(one.getWorld(), x, one.getY(), z);
    }

    boolean tracked(Block block) {
        return duels.values().stream().anyMatch(d -> d.changed.containsKey(block));
    }

    private static final Set<EntityType> CLEANUP_TYPES = EnumSet.of(
            EntityType.END_CRYSTAL, EntityType.TNT, EntityType.FALLING_BLOCK,
            EntityType.ARROW, EntityType.SPECTRAL_ARROW, EntityType.TRIDENT,
            EntityType.WIND_CHARGE, EntityType.BREEZE_WIND_CHARGE,
            EntityType.SNOWBALL, EntityType.EGG, EntityType.ENDER_PEARL,
            EntityType.EXPERIENCE_BOTTLE, EntityType.SPLASH_POTION, EntityType.LINGERING_POTION,
            EntityType.AREA_EFFECT_CLOUD, EntityType.ITEM, EntityType.FIREWORK_ROCKET,
            EntityType.FISHING_BOBBER, EntityType.MINECART, EntityType.TNT_MINECART,
            EntityType.CHEST_MINECART, EntityType.HOPPER_MINECART, EntityType.FURNACE_MINECART);

    private void cleanupArena(Duel d) {
        Location center = arenaCenter(d.arena);
        if (center == null) return;
        double radius = core.getConfig().getDouble("build-radius", 180);
        Location middle = center.clone();
        middle.setY(center.getY() + 64);
        for (Entity entity : center.getWorld().getNearbyEntities(middle, radius, 256, radius)) {
            if (!CLEANUP_TYPES.contains(entity.getType())) continue;
            double dx = entity.getLocation().getX() - middle.getX();
            double dz = entity.getLocation().getZ() - middle.getZ();
            if (dx * dx + dz * dz <= radius * radius) entity.remove();
        }
    }

    void restore(Duel d) {
        d.changed.forEach((block, data) -> block.setBlockData(data, false));
        d.changed.clear();
        cleanupArena(d);
    }

    private boolean hasTotem(Player p) {
        return p.getInventory().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || p.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING;
    }

    private void snapshot(Duel d, Player p, double health) {
        ItemStack[] items = Arrays.stream(p.getInventory().getContents())
                .map(i -> i == null ? null : i.clone()).toArray(ItemStack[]::new);
        snapshots.put(p.getName().toLowerCase(), new Snapshot(p.getName(), items, health, d.hits(p)));
    }

    boolean arenaInUse(String name) {
        return duels.values().stream().anyMatch(d -> d.arena.equals(name));
    }

    boolean frozen(Player p) {
        Duel d = duel(p);
        return d != null && d.countdown >= 0;
    }

    // ---- queue ----

    void enqueue(Player p, String kit, boolean ranked) {
        if (core.game.busy(p)) { Core.msg(p, "Use /leave first."); return; }
        if (!hasArena(core.kits.arenaTag(kit))) { Core.msg(p, "No arena is set up for " + kit + "."); return; }
        queue.put(p.getUniqueId(), new Queued(kit, ranked, System.currentTimeMillis()));
        core.ui.queueItems(p);
        Core.msg(p, "Queued for " + (ranked ? "ranked " : "") + kit + ".");
    }

    void dequeue(UUID id) { queue.remove(id); }

    private void matchmake() {
        List<UUID> ids = new ArrayList<>(queue.keySet());
        for (int i = 0; i < ids.size(); i++) {
            Queued x = queue.get(ids.get(i));
            Player a = Bukkit.getPlayer(ids.get(i));
            if (x == null || a == null) continue;
            for (int j = i + 1; j < ids.size(); j++) {
                Queued y = queue.get(ids.get(j));
                Player b = Bukkit.getPlayer(ids.get(j));
                if (y == null || b == null || !y.kit.equals(x.kit) || y.ranked != x.ranked) continue;
                // ranked Elo range widens the longer someone waits
                long range = 100 + (System.currentTimeMillis() - x.since) / 1000 * 25;
                if (x.ranked && Math.abs(core.stats.elo(a, x.kit) - core.stats.elo(b, x.kit)) > range) continue;
                if (begin(a, b, x.kit, x.ranked)) {
                    again.put(a.getUniqueId(), x);
                    again.put(b.getUniqueId(), x);
                    break;
                }
            }
        }
    }

    // ---- requests ----

    void request(Player from, Player to, String kit) {
        if (!core.kits.exists(kit)) { Core.msg(from, "Unknown kit."); return; }
        if (core.game.busy(from) || core.game.busy(to)) { Core.msg(from, "Both players must be at spawn."); return; }
        Request old = requests.getOrDefault(to.getUniqueId(), Map.of()).get(from.getUniqueId());
        if (old != null && old.expires - System.currentTimeMillis() > 25_000) {
            Core.msg(from, "Wait a few seconds before asking again.");
            return;
        }
        requests.computeIfAbsent(to.getUniqueId(), k -> new HashMap<>())
                .put(from.getUniqueId(), new Request(kit, System.currentTimeMillis() + 30_000));
        Core.msg(from, "Request sent to " + to.getName() + ".");
        Core.msg(to, "&b" + from.getName() + " &7wants a " + kit + " duel.");
        to.sendMessage(Component.text("[Click to accept]", NamedTextColor.GREEN)
                .clickEvent(ClickEvent.runCommand("/duel accept " + from.getName())));
    }

    void accept(Player p, Player from) {
        Map<UUID, Request> mine = requests.getOrDefault(p.getUniqueId(), Map.of());
        Request r = mine.get(from.getUniqueId());
        if (r == null || r.expires < System.currentTimeMillis()) { Core.msg(p, "No request from them."); return; }
        if (core.game.busy(p) || core.game.busy(from)) { Core.msg(p, "Both players must be at spawn."); return; }
        if (begin(from, p, r.kit, false)) {
            mine.remove(from.getUniqueId());
            again.remove(p.getUniqueId());
            again.remove(from.getUniqueId());
        } else Core.msg(p, "No free arena.");
    }

    void rematch(Player p) {
        UUID id = lastOpponent.get(p.getUniqueId());
        Player other = id == null ? null : Bukkit.getPlayer(id);
        if (other == null) { Core.msg(p, "Nobody to rematch."); return; }
        Map<UUID, Request> mine = requests.getOrDefault(p.getUniqueId(), Map.of());
        Request r = mine.get(id);
        if (r != null && r.expires >= System.currentTimeMillis()) accept(p, other);
        else request(p, other, lastKit.get(p.getUniqueId()));
    }

    void forget(UUID id) {
        requests.remove(id);
        requests.values().forEach(m -> m.remove(id));
        lastOpponent.remove(id);
        lastKit.remove(id);
        again.remove(id);
    }

    // ---- match flow ----

    private boolean hasArena(String tag) {
        var section = core.getConfig().getConfigurationSection("arenas");
        return section != null && section.getKeys(false).stream().anyMatch(n -> section.isSet(n + ".1")
                && section.isSet(n + ".2") && section.getString(n + ".tag", "").equals(tag));
    }

    private String freeArena(String tag) {
        var section = core.getConfig().getConfigurationSection("arenas");
        if (section == null) return null;
        List<String> free = new ArrayList<>(section.getKeys(false));
        free.removeIf(n -> !section.isSet(n + ".1") || !section.isSet(n + ".2")
                || !section.getString(n + ".tag", "").equals(tag)
                || duels.values().stream().anyMatch(d -> d.arena.equals(n)));
        return free.isEmpty() ? null : free.get(new Random().nextInt(free.size()));
    }

    private boolean begin(Player a, Player b, String kit, boolean ranked) {
        if (!core.kits.exists(kit)) return false;
        String arena = freeArena(core.kits.arenaTag(kit));
        if (arena == null) return false;
        Duel d = new Duel();
        d.a = a;
        d.b = b;
        d.kit = kit;
        d.arena = arena;
        d.ranked = ranked;
        core.game.reset(a);
        core.game.reset(b);
        duels.put(a.getUniqueId(), d);
        duels.put(b.getUniqueId(), d);
        for (Player p : List.of(a, b)) Core.msg(p, "Match vs &b" + d.other(p).getName() + " &7(" + kit
                + (ranked ? ", " + core.stats.elo(d.other(p), kit) + " Elo" : "") + ")");
        startRound(d);
        return true;
    }

    private void startRound(Duel d) {
        d.round++;
        d.countdown = 3;
        d.hitsA = d.hitsB = 0;
        restore(d);
        String path = "arenas." + d.arena + ".";
        place(d, d.a, path + "1");
        place(d, d.b, path + "2");
        d.floorY = core.getConfig().getLocation(path + "1").getY() - 3;
        countdown(d, d.round);
    }

    private void place(Duel d, Player p, String path) {
        p.setItemOnCursor(null);
        p.closeInventory();
        p.getInventory().clear();
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
        p.getEnderPearls().forEach(pearl -> pearl.remove());
        p.setHealth(p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
        p.setAbsorptionAmount(0);
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.setCooldown(org.bukkit.Material.ENDER_PEARL, 0);
        p.setGameMode(core.kits.isBuild(d.kit) ? GameMode.SURVIVAL : GameMode.ADVENTURE);
        p.teleport(core.getConfig().getLocation(path));
        core.kits.give(p, d.kit);
    }

    private void countdown(Duel d, int round) {
        if (duels.get(d.a.getUniqueId()) != d || d.round != round) return; // over or stale
        String text = d.countdown > 0 ? "§e" + d.countdown : "§aFIGHT";
        d.a.sendTitle(text, "", 0, 20, 5);
        d.b.sendTitle(text, "", 0, 20, 5);
        float pitch = d.countdown > 0 ? 1f : 2f;
        for (Player p : List.of(d.a, d.b)) p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, pitch);
        if (d.countdown-- > 0) Bukkit.getScheduler().runTaskLater(core, () -> countdown(d, round), 20);
    }

    void damage(EntityDamageEvent e, Player p, Player by) {
        Duel d = duel(p);
        if (d == null) { e.setCancelled(true); return; }
        if (d.countdown >= 0 || (by != null && by != d.other(p))) { e.setCancelled(true); return; }
        String mode = core.kits.mode(d.kit);
        if (!mode.isEmpty()) {
            // boxing and sumo: knockback only
            if (by == null) { e.setCancelled(true); return; }
            e.setDamage(0);
            if (by.equals(d.a)) d.hitsA++; else d.hitsB++;
            if (mode.equals("boxing") && d.hits(by) >= 100) {
                e.setCancelled(true);
                lose(p);
            }
            return;
        }
        if (by != null) { if (by.equals(d.a)) d.hitsA++; else d.hitsB++; }
        if (e.getFinalDamage() >= p.getHealth()) {
            if (hasTotem(p)) return; // let vanilla consume the totem instead of ending the round
            e.setCancelled(true);
            lose(p);
        } else if (by != null && e.getDamageSource().getDirectEntity() instanceof AbstractArrow) {
            Core.msg(by, p.getName() + " is at &c" + Core.hearts(p.getHealth() - e.getFinalDamage()) + " hearts");
        }
    }

    void move(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        Duel d = duel(p);
        if (d == null) return;
        if (d.countdown >= 0) {
            if (e.getFrom().getX() != e.getTo().getX() || e.getFrom().getZ() != e.getTo().getZ())
                e.setTo(e.getFrom());
        } else if (core.kits.mode(d.kit).equals("sumo") && e.getTo().getY() < d.floorY) {
            lose(p);
        }
    }

    /** Loses the current round. */
    void lose(Player loser) {
        Duel d = duel(loser);
        Player winner = d.other(loser);
        if (winner.equals(d.a)) d.winsA++; else d.winsB++;
        if (d.wins(winner) >= core.kits.rounds(d.kit)) finish(d, winner);
        else {
            for (Player p : List.of(winner, loser))
                Core.msg(p, winner.getName() + " takes the round (" + d.wins(p) + "-" + d.wins(d.other(p)) + ")");
            startRound(d);
        }
    }

    void forfeit(Player loser) {
        Duel d = duel(loser);
        finish(d, d.other(loser));
    }

    private void finish(Duel d, Player winner) {
        Player loser = d.other(winner);
        String hearts = Core.hearts(winner.getHealth());
        int change = core.stats.duel(winner, loser, d.kit, d.ranked);
        String elo = d.ranked ? " (" + change + " Elo)" : "";
        Core.msg(winner, "&aYou won" + elo + "&7. " + hearts + " hearts left, "
                + d.hits(winner) + " hits vs " + d.hits(loser) + ". &b/rematch");
        Core.msg(loser, "&cYou lost" + elo + "&7. " + winner.getName() + " had " + hearts + " hearts. &b/rematch");
        snapshot(d, winner, winner.getHealth());
        snapshot(d, loser, 0);
        for (Player p : List.of(winner, loser))
            p.sendMessage(Component.text("[View " + d.other(p).getName() + "'s inventory]", NamedTextColor.AQUA)
                    .clickEvent(ClickEvent.runCommand("/inv " + d.other(p).getName())));
        close(d);
        winner.sendTitle("§a§lVICTORY", "§7vs " + loser.getName(), 5, 40, 10);
        loser.sendTitle("§c§lDEFEAT", "§7vs " + winner.getName(), 5, 40, 10);
        winner.playSound(winner.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
    }

    private void close(Duel d) {
        restore(d);
        duels.remove(d.a.getUniqueId());
        duels.remove(d.b.getUniqueId());
        for (Player p : List.of(d.a, d.b)) {
            lastOpponent.put(p.getUniqueId(), d.other(p).getUniqueId());
            lastKit.put(p.getUniqueId(), d.kit);
            core.game.toSpawn(p);
        }
        for (UUID id : new ArrayList<>(d.spectators)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) core.game.toSpawn(p);
        }
    }

    // ---- spectating ----

    void spectate(Player p, Player target) {
        Duel d = target == null ? null : duel(target);
        if (d == null) { Core.msg(p, "They're not in a duel."); return; }
        if (core.game.busy(p)) { Core.msg(p, "Use /leave first."); return; }
        core.game.reset(p);
        d.spectators.add(p.getUniqueId());
        watching.put(p.getUniqueId(), d);
        p.setGameMode(GameMode.SPECTATOR);
        p.teleport(target.getLocation());
        Core.msg(p, "Spectating. /leave to stop.");
    }

    void unspectate(UUID id) {
        Duel d = watching.remove(id);
        if (d != null) d.spectators.remove(id);
    }

    void tick() {
        matchmake();
        long limit = core.getConfig().getLong("match-time-limit", 600) * 1000;
        for (Duel d : new HashSet<>(duels.values())) {
            if (System.currentTimeMillis() - d.started < limit) continue;
            Core.msg(d.a, "Time's up: draw.");
            Core.msg(d.b, "Time's up: draw.");
            close(d);
        }
    }
}
