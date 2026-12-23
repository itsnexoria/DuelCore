package me.duelcore;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Locale;

public class Core extends JavaPlugin {
    Kits kits;
    Stats stats;
    Game game;
    Match match;
    Ui ui;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        kits = new Kits(this);
        stats = new Stats(this);
        game = new Game(this);
        match = new Match(this);
        ui = new Ui(this);
        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) new Placeholders(this).register();
        getServer().getMessenger().registerOutgoingPluginChannel(this, "BungeeCord");
        getServer().getScheduler().runTaskTimer(this, () -> {
            match.tick();
            ui.tick();
        }, 20, 20);
        Bukkit.getOnlinePlayers().forEach(game::toSpawn);
        getServer().getPluginManager().registerEvents(game, this);
        getServer().getPluginManager().registerEvents(new Build(this), this);
        getServer().getScheduler().runTaskTimer(this, stats::save, 6000, 6000);
    }

    @Override
    public void onDisable() {
        if (match != null) match.active().forEach(match::restore);
        if (game != null) Bukkit.getOnlinePlayers().forEach(game::reset);
        if (stats != null) stats.save();
    }

    void toNetworkLobby(Player p) {
        if (game.tagged(p)) { msg(p, "You're in combat."); return; }
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.writeUTF("Connect");
            out.writeUTF(getConfig().getString("lobby-server", "lobby"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        p.sendPluginMessage(this, "BungeeCord", bytes.toByteArray());
    }

    static void msg(CommandSender to, String text) {
        to.sendMessage(ChatColor.translateAlternateColorCodes('&', "&8[&bDuels&8] &7" + text));
    }

    static String hearts(double health) {
        double h = Math.max(0, health) / 2;
        return h == Math.rint(h) ? String.valueOf((int) h) : String.format(Locale.ROOT, "%.1f", h);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] a) {
        if (!(sender instanceof Player p)) {
            msg(sender, "Players only.");
            return true;
        }
        switch (cmd.getName()) {
            case "kit" -> {
                if (a.length > 0) game.joinFfa(p, a[0].toLowerCase());
                else ui.kitMenu(p, "FFA", kits::isFfaAllowed, k -> game.joinFfa(p, k));
            }
            case "duel" -> {
                if (a.length == 0) return false;
                boolean accept = a[0].equalsIgnoreCase("accept");
                if (accept && a.length < 2) return false;
                Player other = Bukkit.getPlayerExact(a[accept ? 1 : 0]);
                if (other == null || other == p) msg(p, "Player not found.");
                else if (accept) match.accept(p, other);
                else if (a.length > 1) match.request(p, other, a[1].toLowerCase());
                else ui.kitMenu(p, "Duel " + other.getName(), k -> true, k -> match.request(p, other, k));
            }
            case "rematch" -> match.rematch(p);
            case "inv" -> {
                var snap = a.length > 0 ? match.snapshots.get(a[0].toLowerCase()) : null;
                if (snap == null) msg(p, "No inventory saved.");
                else if (game.busy(p)) msg(p, "Use /leave first.");
                else ui.inventory(p, snap);
            }
            case "leave", "spawn" -> game.leave(p);
            case "lobby" -> toNetworkLobby(p);
            case "spec" -> {
                if (a.length == 0) return false;
                match.spectate(p, Bukkit.getPlayerExact(a[0]));
            }
            case "editkit" -> {
                if (a.length > 0) game.edit(p, a[0].toLowerCase());
                else ui.kitMenu(p, "Edit kit", k -> true, k -> game.edit(p, k));
            }
            case "savekit" -> game.saveKit(p);
            case "stats" -> stats.show(p, a.length > 0 ? a[0] : p.getName());
            case "top" -> {
                if (a.length > 0 && !kits.exists(a[0].toLowerCase())) msg(p, "Unknown kit.");
                else stats.top(p, a.length > 0 ? a[0].toLowerCase() : null);
            }
            case "dcreload" -> {
                reloadConfig();
                msg(p, "Reloaded.");
            }
            case "setspawn", "setffa" -> {
                getConfig().set(cmd.getName().equals("setspawn") ? "spawn" : "ffa", p.getLocation());
                saveConfig();
                msg(p, "Saved.");
            }
            case "arena" -> {
                if (a.length > 1 && !a[1].matches("[A-Za-z0-9_-]+")) {
                    msg(p, "Arena names: letters, numbers, _ and - only.");
                    return true;
                }
                if (a.length == 1 && a[0].equalsIgnoreCase("list")) {
                    var s = getConfig().getConfigurationSection("arenas");
                    if (s == null) msg(p, "Arenas: none");
                    else for (String n : s.getKeys(false))
                        msg(p, "&f" + n + " &7[" + s.getString(n + ".tag", "normal") + "] "
                                + (!s.isSet(n + ".1") || !s.isSet(n + ".2") ? "&cmissing a spawn"
                                : match.arenaInUse(n) ? "&ein use" : "&aready"));
                } else if (a.length == 2 && a[0].equalsIgnoreCase("delete")) {
                    if (match.arenaInUse(a[1])) msg(p, "That arena is in use.");
                    else {
                        getConfig().set("arenas." + a[1], null);
                        saveConfig();
                        msg(p, "Deleted.");
                    }
                } else if (a.length == 3 && a[0].equalsIgnoreCase("set") && a[2].matches("[12]")) {
                    getConfig().set("arenas." + a[1] + "." + a[2], p.getLocation());
                    saveConfig();
                    msg(p, "Arena " + a[1] + " spawn " + a[2] + " saved.");
                } else if (a.length == 3 && a[0].equalsIgnoreCase("tag")) {
                    getConfig().set("arenas." + a[1] + ".tag", a[2].toLowerCase());
                    saveConfig();
                    msg(p, "Tagged.");
                } else return false;
            }
            default -> { return false; }
        }
        return true;
    }
}
