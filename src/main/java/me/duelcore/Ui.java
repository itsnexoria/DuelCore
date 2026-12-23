package me.duelcore;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scoreboard.*;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Menus, spawn hotbar and sidebar. */
class Ui {
    static class Menu implements InventoryHolder {
        private Inventory inv;
        private final List<Runnable> actions = new ArrayList<>();
        public Inventory getInventory() { return inv; }
        void click(Player p, int slot) {
            if (slot < 0 || slot >= actions.size()) return;
            p.closeInventory();
            actions.get(slot).run();
        }
    }

    private final Core core;
    private final NamespacedKey key;

    Ui(Core core) {
        this.core = core;
        key = new NamespacedKey(core, "action");
    }

    void kitMenu(Player p, String title, Predicate<String> filter, Consumer<String> pick) {
        List<String> kits = core.kits.names().stream().filter(filter).limit(54).toList();
        int rows = Math.max(1, (kits.size() + 8) / 9);
        Menu menu = new Menu();
        menu.inv = Bukkit.createInventory(menu, rows * 9, title);
        for (String kit : kits) {
            String description = core.kits.description(kit);
            menu.inv.setItem(menu.actions.size(), item(core.kits.icon(kit), core.kits.display(kit),
                    description == null ? List.of() : List.of("§7" + description), null));
            menu.actions.add(() -> pick.accept(kit));
        }
        p.openInventory(menu.inv);
    }

    /** Read-only view of a player's inventory at the end of their last duel. */
    void inventory(Player viewer, Match.Snapshot s) {
        Menu menu = new Menu();
        menu.inv = Bukkit.createInventory(menu, 54, s.name() + "'s inventory");
        for (int i = 0; i < s.items().length && i < 45; i++)
            if (s.items()[i] != null) menu.inv.setItem(i, s.items()[i].clone());
        menu.inv.setItem(49, item(Material.PAPER,
                "§f" + Core.hearts(s.health()) + " hearts, " + s.hits() + " hits", null));
        viewer.openInventory(menu.inv);
    }

    private ItemStack item(Material type, String name, String action) {
        return item(type, name, List.of(), action);
    }

    private ItemStack item(Material type, String name, List<String> lore, String action) {
        ItemStack item = new ItemStack(type);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(name);
        if (!lore.isEmpty()) meta.setLore(lore);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        if (action != null) meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, action);
        item.setItemMeta(meta);
        return item;
    }

    void spawnItems(Player p) {
        var inv = p.getInventory();
        inv.setItem(0, item(Material.IRON_SWORD, "§aUnranked Queue", "unranked"));
        inv.setItem(1, item(Material.DIAMOND_SWORD, "§6Ranked Queue", "ranked"));
        inv.setItem(3, item(Material.COMPASS, "§bKitPvP FFA", "ffa"));
        inv.setItem(5, item(Material.BOOK, "§eKit Editor", "edit"));
        if (core.match.again.containsKey(p.getUniqueId()))
            inv.setItem(7, item(Material.PAPER, "§dPlay Again", "again"));
        inv.setItem(8, item(Material.RED_BED, "§cBack to Lobby", "lobby"));
    }

    void queueItems(Player p) {
        p.getInventory().clear();
        p.getInventory().setItem(8, item(Material.RED_DYE, "§cLeave Queue", "leave"));
    }

    boolean useItem(Player p, ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        String action = item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (action == null) return false;
        switch (action) {
            case "unranked", "ranked" -> {
                boolean ranked = action.equals("ranked");
                kitMenu(p, ranked ? "Ranked" : "Unranked", k -> true, k -> core.match.enqueue(p, k, ranked));
            }
            case "ffa" -> kitMenu(p, "FFA", core.kits::isFfaAllowed, k -> core.game.joinFfa(p, k));
            case "edit" -> kitMenu(p, "Edit kit", k -> true, k -> core.game.edit(p, k));
            case "again" -> {
                Match.Queued q = core.match.again.get(p.getUniqueId());
                if (q != null) core.match.enqueue(p, q.kit(), q.ranked());
            }
            case "lobby" -> core.toNetworkLobby(p);
            case "leave" -> core.game.toSpawn(p);
        }
        return true;
    }

    // ---- sidebar ----

    private static final int LINES = 6;
    private final Map<UUID, List<String>> sidebarLines = new HashMap<>();

    private Scoreboard create() {
        Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective side = board.registerNewObjective("side", Criteria.DUMMY,
                "§b§l" + core.getConfig().getString("server-name", "DUELS"));
        side.setDisplaySlot(DisplaySlot.SIDEBAR);
        side.numberFormat(NumberFormat.blank());
        board.registerNewTeam("dc");
        Objective hp = board.registerNewObjective("hp", Criteria.HEALTH, "§c❤");
        hp.setDisplaySlot(DisplaySlot.BELOW_NAME);
        return board;
    }

    private List<String> lines(Player p) {
        Match.Duel d = core.match.duel(p);
        if (d != null) {
            Player o = d.other(p);
            long secs = (System.currentTimeMillis() - d.started) / 1000;
            return List.of("§7Vs §f" + o.getName(), "§7Kit §f" + d.kit,
                    "§7Ping §a" + p.getPing() + " §7/ §c" + o.getPing(),
                    "§7Hits §a" + d.hits(p) + " §7/ §c" + d.hits(o),
                    "§7Rounds §a" + d.wins(p) + " §7/ §c" + d.wins(o),
                    "§7Time §f" + secs / 60 + ":" + String.format("%02d", secs % 60));
        }
        String id = p.getUniqueId().toString();
        if (core.game.ffa.containsKey(p.getUniqueId()))
            return List.of("§7Kit §f" + core.game.ffa.get(p.getUniqueId()),
                    "§7Kills §f" + core.stats.get(id, "kills"),
                    "§7Deaths §f" + core.stats.get(id, "deaths"),
                    "§7Streak §f" + core.stats.get(id, "streak"),
                    core.game.tagged(p) ? "§cIn combat" : "§aSafe to leave");
        Match.Queued q = core.match.queue.get(p.getUniqueId());
        return List.of("§7Online §f" + Bukkit.getOnlinePlayers().size(),
                "§7Dueling §f" + core.match.playing(),
                "§7Wins §f" + core.stats.get(id, "wins"),
                "§7Losses §f" + core.stats.get(id, "losses"),
                q == null ? "" : "§eQueued: " + q.kit(),
                q == null ? "" : "§7" + (System.currentTimeMillis() - q.since()) / 1000 + "s");
    }

    void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Scoreboard board = p.getScoreboard();
            boolean own = board.getObjective("side") != null && board.getTeam("dc") != null;
            List<String> lines = lines(p).stream()
                    .filter(line -> line != null && !line.isEmpty()).limit(LINES).toList();
            if (!own) {
                board = create();
                p.setScoreboard(board);
                sidebarLines.remove(p.getUniqueId());
            }
            if (lines.equals(sidebarLines.get(p.getUniqueId()))) continue;
            Objective side = board.getObjective("side");
            for (String entry : new ArrayList<>(board.getEntries())) board.resetScores(entry);
            for (int i = 0; i < lines.size(); i++) {
                String entry = lines.get(i) + "§r§" + Integer.toHexString(i);
                side.getScore(entry).setScore(lines.size() - i);
            }
            sidebarLines.put(p.getUniqueId(), lines);
        }
    }

    void remove(Player p) {
        sidebarLines.remove(p.getUniqueId());
        p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
    }
}
