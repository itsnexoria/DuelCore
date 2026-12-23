package me.duelcore;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.List;

class Stats {
    private final Core core;
    private final File file;
    private final YamlConfiguration data;

    Stats(Core core) {
        this.core = core;
        file = new File(core.getDataFolder(), "stats.yml");
        data = YamlConfiguration.loadConfiguration(file);
    }

    int get(String id, String key) { return data.getInt(id + "." + key); }

    int get(String id, String key, int fallback) { return data.getInt(id + "." + key, fallback); }

    String name(String id) { return data.getString(id + ".name", "?"); }

    private record Board(List<String> ids, long expires) {}
    private final Map<String, Board> boards = new HashMap<>();

    /** Top 10 player ids for a stat key, best first. Cached for 10 seconds. */
    synchronized List<String> ranked(String key) {
        Board cached = boards.get(key);
        if (cached != null && cached.expires > System.currentTimeMillis()) return cached.ids;
        List<String> ids = data.getKeys(false).stream()
                .filter(id -> data.isSet(id + "." + key))
                .sorted(Comparator.comparingInt((String id) -> get(id, key)).reversed())
                .limit(10)
                .toList();
        boards.put(key, new Board(ids, System.currentTimeMillis() + 10_000));
        return ids;
    }

    private void add(Player p, String key) {
        String id = p.getUniqueId().toString();
        data.set(id + ".name", p.getName());
        data.set(id + "." + key, get(id, key) + 1);
    }

    void kill(Player killer, Player victim) {
        add(killer, "kills");
        add(killer, "streak");
        death(victim);
        int streak = get(killer.getUniqueId().toString(), "streak");
        if (streak % 5 == 0) core.getServer().getOnlinePlayers()
                .forEach(p -> Core.msg(p, "&b" + killer.getName() + " &7is on a " + streak + " killstreak!"));
    }

    void death(Player p) {
        add(p, "deaths");
        data.set(p.getUniqueId() + ".streak", 0);
    }

    int elo(Player p, String kit) { return data.getInt(p.getUniqueId() + ".elo." + kit, 1000); }

    /** Records the result and returns the Elo change (0 if unranked). */
    int duel(Player winner, Player loser, String kit, boolean ranked) {
        add(winner, "wins");
        add(loser, "losses");
        add(winner, "winstreak");
        data.set(loser.getUniqueId() + ".winstreak", 0);
        if (!ranked) return 0;
        int w = elo(winner, kit), l = elo(loser, kit);
        int change = (int) Math.max(1, Math.round(32 * (1 - 1 / (1 + Math.pow(10, (l - w) / 400.0)))));
        data.set(winner.getUniqueId() + ".elo." + kit, w + change);
        data.set(loser.getUniqueId() + ".elo." + kit, l - change);
        return change;
    }

    ItemStack[] layout(Player p, String kit) {
        List<?> list = data.getList(p.getUniqueId() + ".layout." + kit);
        return list == null ? null : list.stream().map(o -> (ItemStack) o).toArray(ItemStack[]::new);
    }

    void saveLayout(Player p, String kit, ItemStack[] items) {
        data.set(p.getUniqueId() + ".layout." + kit, Arrays.asList(items));
        save();
    }

    /** Top 10 by Elo for a kit, or by duel wins when kit is null. */
    void top(Player to, String kit) {
        String key = kit == null ? "wins" : "elo." + kit;
        Core.msg(to, "&bTop 10 " + (kit == null ? "duel wins" : kit + " Elo"));
        int rank = 0;
        for (String id : ranked(key))
            Core.msg(to, ++rank + ". &f" + name(id) + " &b" + get(id, key));
    }

    void show(Player to, String name) {
        for (String id : data.getKeys(false)) {
            if (!name.equalsIgnoreCase(data.getString(id + ".name"))) continue;
            Core.msg(to, "&b" + data.getString(id + ".name")
                    + "&7: kills " + get(id, "kills") + ", deaths " + get(id, "deaths")
                    + ", streak " + get(id, "streak")
                    + ", win streak " + get(id, "winstreak") + ", duel wins " + get(id, "wins") + ", losses " + get(id, "losses"));
            return;
        }
        Core.msg(to, "No stats yet.");
    }

    void save() {
        try {
            data.save(file);
        } catch (IOException e) {
            core.getLogger().warning("Could not save stats: " + e.getMessage());
        }
    }
}
