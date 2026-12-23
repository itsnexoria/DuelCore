package me.duelcore;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.event.player.*;

import java.util.*;

class Game implements Listener {
    private record Hit(UUID attacker, long time) {}

    private final Core core;
    final Map<UUID, String> ffa = new HashMap<>();              // player -> kit
    final Map<UUID, String> editing = new HashMap<>();          // player -> kit
    private final Map<UUID, Hit> hits = new HashMap<>();
    private final Map<UUID, Long> protectedUntil = new HashMap<>();

    Game(Core core) { this.core = core; }

    boolean busy(Player p) {
        UUID id = p.getUniqueId();
        return core.match.inDuel(p) || core.match.spectating(p) || ffa.containsKey(id) || editing.containsKey(id);
    }

    boolean tagged(Player p) {
        Hit hit = hits.get(p.getUniqueId());
        return hit != null && System.currentTimeMillis() - hit.time < 10_000;
    }

    private boolean hasTotem(Player p) {
        return p.getInventory().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || p.getInventory().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING;
    }

    private boolean builder(Player p) { return p.getGameMode() == GameMode.CREATIVE; }

    /** Clears all match state and gear. Does not teleport. */
    void reset(Player p) {
        UUID id = p.getUniqueId();
        ffa.remove(id);
        editing.remove(id);
        core.match.dequeue(id);
        core.match.unspectate(id);
        hits.remove(id);
        protectedUntil.remove(id);
        p.setItemOnCursor(null);
        p.closeInventory(); // returns crafting-grid items before the clear
        p.getInventory().clear();
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
        p.getEnderPearls().forEach(pearl -> pearl.remove());
        p.setHealth(p.getAttribute(Attribute.MAX_HEALTH).getValue());
        p.setAbsorptionAmount(0);
        p.setFoodLevel(20);
        p.setSaturation(10);
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.setCooldown(Material.ENDER_PEARL, 0);
    }

    void toSpawn(Player p) {
        reset(p);
        p.setGameMode(GameMode.ADVENTURE);
        Location spawn = core.getConfig().getLocation("spawn");
        p.teleport(spawn != null ? spawn : p.getWorld().getSpawnLocation());
        core.ui.spawnItems(p);
    }

    void joinFfa(Player p, String kit) {
        Location spawn = core.getConfig().getLocation("ffa");
        if (spawn == null) { Core.msg(p, "FFA spawn isn't set."); return; }
        if (!core.kits.exists(kit)) { Core.msg(p, "Unknown kit."); return; }
        if (!core.kits.isFfaAllowed(kit)) { Core.msg(p, "That kit isn't available in FFA."); return; }
        if (busy(p)) { Core.msg(p, "Use /leave first."); return; }
        reset(p);
        p.setGameMode(GameMode.ADVENTURE);
        p.teleport(spawn);
        core.kits.give(p, kit);
        ffa.put(p.getUniqueId(), kit);
        protectedUntil.put(p.getUniqueId(), System.currentTimeMillis() + 3000);
    }

    void edit(Player p, String kit) {
        if (!core.kits.exists(kit)) { Core.msg(p, "Unknown kit."); return; }
        if (busy(p)) { Core.msg(p, "Use /leave first."); return; }
        reset(p);
        core.kits.give(p, kit);
        editing.put(p.getUniqueId(), kit);
        Core.msg(p, "Rearrange your " + kit + " kit, then &a/savekit&7. /leave cancels.");
    }

    void saveKit(Player p) {
        String kit = editing.get(p.getUniqueId());
        if (kit == null) { Core.msg(p, "Use /editkit first."); return; }
        ItemStack[] layout = p.getInventory().getStorageContents().clone();
        for (int i = 0; i < layout.length; i++) if (layout[i] != null) layout[i] = layout[i].clone();
        ItemStack cursor = p.getItemOnCursor();
        if (cursor.getType() != Material.AIR) { Core.msg(p, "Put down the item first."); return; }
        core.stats.saveLayout(p, kit, layout);
        toSpawn(p);
        Core.msg(p, "Layout saved.");
    }

    /** Restocks a killer without clearing their combat tag. */
    private void refill(Player p, String kit) {
        p.setItemOnCursor(null);
        p.closeInventory();
        p.getInventory().clear();
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
        p.setHealth(p.getAttribute(Attribute.MAX_HEALTH).getValue());
        core.kits.give(p, kit);
    }

    private void die(Player victim) {
        if (core.match.inDuel(victim)) { core.match.lose(victim); return; }
        if (!ffa.containsKey(victim.getUniqueId())) return;
        Player killer = tagged(victim) ? Bukkit.getPlayer(hits.get(victim.getUniqueId()).attacker) : null;
        if (killer != null && ffa.containsKey(killer.getUniqueId())) {
            core.stats.kill(killer, victim);
            Core.msg(killer, "You killed &b" + victim.getName());
            Core.msg(victim, "Killed by &b" + killer.getName());
            String kit = ffa.get(killer.getUniqueId());
            refill(killer, kit);
        } else core.stats.death(victim);
        hits.values().removeIf(h -> h.attacker.equals(victim.getUniqueId()));
        toSpawn(victim);
    }

    void leave(Player p) {
        if (core.match.inDuel(p)) core.match.forfeit(p);
        else if (tagged(p)) Core.msg(p, "You're in combat.");
        else toSpawn(p);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Player by = e.getDamageSource().getCausingEntity() instanceof Player x && x != p ? x : null;
        if (core.match.inDuel(p)) {
            core.match.damage(e, p, by);
            return;
        }
        boolean allowed = ffa.containsKey(p.getUniqueId())
                && protectedUntil.getOrDefault(p.getUniqueId(), 0L) < System.currentTimeMillis()
                && (by == null || ffa.containsKey(by.getUniqueId()));
        if (!allowed) {
            e.setCancelled(true);
            if (!busy(p) && e.getCause() == EntityDamageEvent.DamageCause.VOID) toSpawn(p);
            return;
        }
        if (by != null) {
            protectedUntil.remove(by.getUniqueId()); // attacking ends spawn protection
            long now = System.currentTimeMillis();
            hits.put(p.getUniqueId(), new Hit(by.getUniqueId(), now));
            hits.put(by.getUniqueId(), new Hit(p.getUniqueId(), now));
        }
        // intercept lethal damage so nobody sees the death screen
        if (e.getFinalDamage() >= p.getHealth()) {
            if (hasTotem(p)) return; // let vanilla consume the totem
            e.setCancelled(true);
            die(p);
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) { // fallback if something bypasses onDamage
        e.getDrops().clear();
        e.setDroppedExp(0);
        die(e.getEntity());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Location lobby = core.getConfig().getLocation("spawn");
        if (lobby != null) e.setRespawnLocation(lobby);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { toSpawn(e.getPlayer()); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        if (core.match.inDuel(p)) core.match.forfeit(p);
        else if (tagged(p)) die(p); // combat log
        reset(p);
        core.match.forget(p.getUniqueId());
        core.ui.remove(p);
    }

    @EventHandler
    public void onMove(PlayerMoveEvent e) { core.match.move(e); }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent e) {
        if (e.getCause() == PlayerTeleportEvent.TeleportCause.SPECTATE
                && core.match.spectating(e.getPlayer())) e.setCancelled(true);
    }

    private boolean interactive(Block block) {
        Material type = block.getType();
        if (type == Material.RESPAWN_ANCHOR || type == Material.RAIL || type == Material.POWERED_RAIL
                || type == Material.DETECTOR_RAIL || type == Material.ACTIVATOR_RAIL) return false;
        return type.isInteractable() || block.getState() instanceof org.bukkit.inventory.InventoryHolder;
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        String kit = core.match.inDuel(p) ? core.match.kit(p) : ffa.get(p.getUniqueId());
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && !builder(p)) {
            Block clicked = e.getClickedBlock();
            boolean build = kit != null && core.kits.isBuild(kit);
            if (!build || (clicked != null && interactive(clicked))) {
                e.setUseInteractedBlock(Event.Result.DENY);
            }
        }
        if (core.match.frozen(p) || editing.containsKey(p.getUniqueId())) { e.setCancelled(true); return; }
        if (!busy(p) && core.ui.useItem(p, e.getItem())) { e.setCancelled(true); return; }
        boolean right = e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK;
        EquipmentSlot hand = e.getHand() == null ? EquipmentSlot.HAND : e.getHand();
        ItemStack held = hand == EquipmentSlot.OFF_HAND
                ? p.getInventory().getItemInOffHand() : p.getInventory().getItemInMainHand();
        if (right && kit != null && core.kits.isSoup(kit) && held != null
                && held.getType() == Material.MUSHROOM_STEW) {
            double max = p.getAttribute(Attribute.MAX_HEALTH).getValue();
            if (p.getHealth() >= max) return;
            e.setCancelled(true);
            p.setHealth(Math.min(max, p.getHealth() + 7));
            ItemStack bowl = new ItemStack(Material.BOWL);
            if (hand == EquipmentSlot.OFF_HAND) p.getInventory().setItemInOffHand(bowl);
            else p.getInventory().setItemInMainHand(bowl);
        }
    }

    @EventHandler
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        boolean fighting = core.match.inDuel(p) || ffa.containsKey(p.getUniqueId());
        boolean isEditing = editing.containsKey(p.getUniqueId());
        if ((!fighting && !isEditing) || p.hasPermission("duelcore.admin")) return;
        String cmd = e.getMessage().split(" ")[0].toLowerCase();
        List<String> allowed = fighting
                ? List.of("/leave", "/spawn", "/lobby", "/hub", "/msg", "/r")
                : List.of("/savekit", "/leave", "/spawn", "/lobby", "/hub");
        if (!allowed.contains(cmd)) {
            e.setCancelled(true);
            Core.msg(p, fighting ? "Commands are blocked while fighting. Use /leave."
                    : "Commands are blocked while editing. Use /savekit or /leave.");
        }
    }

    @EventHandler
    public void onMenu(InventoryClickEvent e) {
        Player p = (Player) e.getWhoClicked();
        if (e.getView().getTopInventory().getHolder() instanceof Ui.Menu menu) {
            e.setCancelled(true);
            menu.click(p, e.getRawSlot());
        } else if (!busy(p) && !builder(p)) e.setCancelled(true);
        else if (editing.containsKey(p.getUniqueId())
                && (e.getClick() == ClickType.SWAP_OFFHAND || e.getSlotType() == InventoryType.SlotType.ARMOR
                || e.getView().getTopInventory().getType() != InventoryType.CRAFTING
                || e.getRawSlot() < 5 || e.getRawSlot() == 45)) e.setCancelled(true);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Ui.Menu
                || editing.containsKey(e.getWhoClicked().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        Player p = e.getPlayer();
        boolean fighting = core.match.inDuel(p) || ffa.containsKey(p.getUniqueId());
        if (fighting && e.getItemDrop().getItemStack().getType() == Material.BOWL) e.getItemDrop().remove();
        else if (!builder(p)) e.setCancelled(true);
    }

    @EventHandler
    public void onRightClickPlayer(PlayerInteractEntityEvent e) {
        Player p = e.getPlayer();
        if (e.getHand() != EquipmentSlot.HAND || !(e.getRightClicked() instanceof Player other)
                || busy(p) || busy(other)) return;
        core.ui.kitMenu(p, "Duel " + other.getName(), k -> true, k -> core.match.request(p, other, k));
    }

    @EventHandler
    public void onHunger(FoodLevelChangeEvent e) { e.setCancelled(true); }

    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        if ((!busy(p) && !builder(p)) || editing.containsKey(p.getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && !builder(p)) e.setCancelled(true);
    }

    @EventHandler
    public void onArrowPickup(PlayerPickupArrowEvent e) { e.setCancelled(true); }

    @EventHandler(ignoreCancelled = true)
    public void onPearl(ProjectileLaunchEvent e) {
        if (!(e.getEntity() instanceof EnderPearl pearl) || !(pearl.getShooter() instanceof Player p)) return;
        int ticks = Math.max(0, core.getConfig().getInt("pearl-cooldown", 16)) * 20;
        // next tick, so vanilla's 1s cooldown doesn't overwrite it
        Bukkit.getScheduler().runTask(core, () -> {
            if (busy(p)) p.setCooldown(Material.ENDER_PEARL, ticks);
        });
    }

    @EventHandler
    public void onSpawn(CreatureSpawnEvent e) {
        if (e.getSpawnReason() == CreatureSpawnEvent.SpawnReason.NATURAL) e.setCancelled(true);
    }
}
