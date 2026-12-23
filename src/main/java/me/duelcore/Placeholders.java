package me.duelcore;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

/**
 * %duelcore_kills|deaths|streak|wins|losses|playing%
 * %duelcore_elo_<kit>%
 * %duelcore_top_<wins|elo:kit>_<1-10>_<name|value>%
 */
class Placeholders extends PlaceholderExpansion {
    private final Core core;

    Placeholders(Core core) { this.core = core; }

    @Override public String getIdentifier() { return "duelcore"; }
    @Override public String getAuthor() { return "DuelCore"; }
    @Override public String getVersion() { return core.getDescription().getVersion(); }
    @Override public boolean persist() { return true; }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (params.equals("playing")) return String.valueOf(core.match.playing());
        if (params.startsWith("top_")) return top(params.substring(4));
        if (player == null) return "";
        String id = player.getUniqueId().toString();
        if (params.startsWith("elo_"))
            return String.valueOf(core.stats.get(id, "elo." + params.substring(4), 1000));
        return switch (params) {
            case "kills", "deaths", "streak", "winstreak", "wins", "losses" -> String.valueOf(core.stats.get(id, params));
            default -> null;
        };
    }

    // <wins|elo:kit>_<rank>_<name|value>, split from the right so kit names may contain "_"
    private String top(String params) {
        int last = params.lastIndexOf('_');
        int mid = params.lastIndexOf('_', last - 1);
        if (mid < 0) return null;
        String board = params.substring(0, mid);
        String key = board.startsWith("elo:") ? "elo." + board.substring(4) : board;
        int rank;
        try {
            rank = Integer.parseInt(params.substring(mid + 1, last));
        } catch (NumberFormatException e) {
            return null;
        }
        var ids = core.stats.ranked(key);
        if (rank < 1 || rank > ids.size()) return "-";
        String id = ids.get(rank - 1);
        return params.endsWith("_name") ? core.stats.name(id) : String.valueOf(core.stats.get(id, key));
    }
}
