package me.duelcore;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.inventory.ItemStack;

/** Block rules for build kits. Every change is remembered in the duel and undone after the round. */
class Build implements Listener {
    private final Core core;

    Build(Core core) { this.core = core; }

    private Match.Duel building(Player p) {
        Match.Duel d = core.match.duel(p);
        return d != null && d.countdown < 0 && core.kits.isBuild(d.kit) ? d : null;
    }

    /** Stops players building up out of the arena or across into another one. */
    private boolean inBounds(Match.Duel d, Block b) {
        Location center = core.match.arenaCenter(d.arena);
        if (center == null || !b.getWorld().equals(center.getWorld())) return false;
        Location spawn = core.getConfig().getLocation("arenas." + d.arena + ".1");
        double baseY = spawn == null ? center.getY() : spawn.getY();
        double dx = b.getX() + 0.5 - center.getX();
        double dz = b.getZ() + 0.5 - center.getZ();
        double radius = core.getConfig().getDouble("build-radius", 180);
        double maxY = baseY + core.getConfig().getInt("build-height", 64);
        double minY = Math.max(b.getWorld().getMinHeight(), baseY - 64);
        return dx * dx + dz * dz <= radius * radius && b.getY() >= minY && b.getY() <= maxY;
    }

    private boolean nearArena(Location location) {
        if (location.getWorld() == null) return false;
        var section = core.getConfig().getConfigurationSection("arenas");
        if (section == null) return false;
        double radius = core.getConfig().getDouble("build-radius", 180) + 16;
        for (String name : section.getKeys(false)) {
            Location center = core.match.arenaCenter(name);
            if (center == null || !location.getWorld().equals(center.getWorld())) continue;
            double dx = location.getX() - center.getX();
            double dz = location.getZ() - center.getZ();
            if (dx * dx + dz * dz <= radius * radius) return true;
        }
        return false;
    }

    private boolean creative(Player p) { return p.getGameMode() == org.bukkit.GameMode.CREATIVE; }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (creative(e.getPlayer())) return;
        Match.Duel d = building(e.getPlayer());
        if (d == null || !inBounds(d, e.getBlock())) e.setCancelled(true);
        else d.changed.putIfAbsent(e.getBlock(), e.getBlockReplacedState().getBlockData());
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (creative(p)) return;
        Match.Duel d = building(p);
        if (d == null || !d.changed.containsKey(e.getBlock())) { // arena blocks are protected
            e.setCancelled(true);
            return;
        }
        e.setDropItems(false);
        Material type = e.getBlock().getType();
        if (type == Material.COBBLESTONE) p.getInventory().addItem(new ItemStack(type));
    }

    @EventHandler(ignoreCancelled = true)
    public void onEmpty(PlayerBucketEmptyEvent e) {
        if (creative(e.getPlayer())) return;
        Match.Duel d = building(e.getPlayer());
        // air only, so arena blocks never get waterlogged
        if (d == null || !e.getBlock().getType().isAir() || !inBounds(d, e.getBlock())) e.setCancelled(true);
        else d.changed.putIfAbsent(e.getBlock(), e.getBlock().getBlockData());
    }

    @EventHandler(ignoreCancelled = true)
    public void onFill(PlayerBucketFillEvent e) {
        if (creative(e.getPlayer())) return;
        Match.Duel d = building(e.getPlayer());
        if (d == null || !d.changed.containsKey(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        for (Match.Duel d : core.match.active()) {
            if (!d.changed.containsKey(e.getBlock())) continue;
            if (inBounds(d, e.getToBlock())) d.changed.putIfAbsent(e.getToBlock(), e.getToBlock().getBlockData());
            else e.setCancelled(true);
            return;
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onEntityExplode(EntityExplodeEvent e) {
        if (!nearArena(e.getLocation())) return;
        e.blockList().removeIf(block -> !core.match.tracked(block));
        e.setYield(0f);
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (!nearArena(e.getBlock().getLocation())) return;
        e.blockList().removeIf(block -> !core.match.tracked(block));
        e.setYield(0f);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent e) {
        Player p = e.getPlayer();
        if (p == null || creative(p)) return;
        Match.Duel d = building(p);
        if (d == null || e.getBlock() == null || !inBounds(d, e.getBlock())) e.setCancelled(true);
    }

    @EventHandler
    public void onIgnite(BlockIgniteEvent e) {
        if (e.getPlayer() == null || !creative(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onBurn(BlockBurnEvent e) { e.setCancelled(true); }

    @EventHandler
    public void onSpread(BlockSpreadEvent e) {
        if (e.getSource().getType() == Material.FIRE) e.setCancelled(true);
    }

    @EventHandler
    public void onRegen(EntityRegainHealthEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Match.Duel d = core.match.duel(p);
        var reason = e.getRegainReason();
        if (d != null && core.getConfig().getBoolean("kits." + d.kit + ".no-regen")
                && (reason == EntityRegainHealthEvent.RegainReason.SATIATED
                || reason == EntityRegainHealthEvent.RegainReason.REGEN)) e.setCancelled(true);
    }
}
