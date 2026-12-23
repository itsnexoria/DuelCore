package me.duelcore;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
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
        Location spawn = core.getConfig().getLocation("arenas." + d.arena + ".1");
        return spawn != null && b.getWorld().equals(spawn.getWorld())
                && b.getY() <= spawn.getY() + core.getConfig().getInt("build-height", 8)
                && Math.abs(b.getX() - spawn.getX()) <= 60 && Math.abs(b.getZ() - spawn.getZ()) <= 60;
    }

    private boolean creative(Player p) { return p.getGameMode() == org.bukkit.GameMode.CREATIVE; }

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        if (creative(e.getPlayer())) return;
        Match.Duel d = building(e.getPlayer());
        if (d == null || !inBounds(d, e.getBlock())) e.setCancelled(true);
        else d.changed.putIfAbsent(e.getBlock(), e.getBlockReplacedState().getBlockData());
    }

    @EventHandler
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

    @EventHandler
    public void onEmpty(PlayerBucketEmptyEvent e) {
        if (creative(e.getPlayer())) return;
        Match.Duel d = building(e.getPlayer());
        // air only, so arena blocks never get waterlogged
        if (d == null || !e.getBlock().getType().isAir() || !inBounds(d, e.getBlock())) e.setCancelled(true);
        else d.changed.putIfAbsent(e.getBlock(), e.getBlock().getBlockData());
    }

    @EventHandler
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
