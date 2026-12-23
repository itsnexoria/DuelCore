package me.duelcore;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;
import java.util.List;

class Kits {
    private final Core core;

    Kits(Core core) { this.core = core; }

    boolean exists(String kit) {
        return core.getConfig().isConfigurationSection("kits." + kit);
    }

    boolean isBuild(String kit) {
        return core.getConfig().getBoolean("kits." + kit + ".build");
    }

    boolean isSoup(String kit) {
        return core.getConfig().getBoolean("kits." + kit + ".soup");
    }

    boolean isDuelOnly(String kit) {
        return core.getConfig().getBoolean("kits." + kit + ".duel-only");
    }

    boolean isFfaAllowed(String kit) {
        if (!exists(kit) || !mode(kit).isEmpty() || isDuelOnly(kit)) return false;
        List<String> pool = core.getConfig().getStringList("ffa-kits");
        return pool.isEmpty() || pool.contains(kit);
    }

    String display(String kit) {
        String display = core.getConfig().getString("kits." + kit + ".display", "");
        if (display == null || display.isBlank()) return "§b" + kit;
        return ChatColor.translateAlternateColorCodes('&', display);
    }

    String description(String kit) {
        String description = core.getConfig().getString("kits." + kit + ".description", "");
        return description == null || description.isBlank() ? null : description;
    }

    List<String> names() {
        var s = core.getConfig().getConfigurationSection("kits");
        return s == null ? List.of() : new ArrayList<>(s.getKeys(false));
    }

    String mode(String kit) { return core.getConfig().getString("kits." + kit + ".mode", ""); }

    int rounds(String kit) { return core.getConfig().getInt("kits." + kit + ".rounds", 1); }

    String arenaTag(String kit) { return core.getConfig().getString("kits." + kit + ".arena", ""); }

    Material icon(String kit) {
        Material m = Material.matchMaterial(core.getConfig().getString("kits." + kit + ".icon", "STONE"));
        return m == null ? Material.STONE : m;
    }

    /** Applies the saved layout only if it holds exactly the same items as the current kit. */
    private void applyLayout(Player p, String kit) {
        ItemStack[] saved = core.stats.layout(p, kit);
        if (saved != null && sameItems(saved, p.getInventory().getStorageContents()))
            p.getInventory().setStorageContents(saved);
    }

    boolean sameItems(ItemStack[] a, ItemStack[] b) {
        return fingerprint(a).equals(fingerprint(b));
    }

    private List<String> fingerprint(ItemStack[] items) {
        return Arrays.stream(items).filter(Objects::nonNull).map(ItemStack::toString).sorted().toList();
    }

    void give(Player p, String kit) {
        var inv = p.getInventory();
        for (String line : core.getConfig().getStringList("kits." + kit + ".items")) {
            try {
                give(p, parse(line));
            } catch (RuntimeException e) {
                core.getLogger().warning("Bad item in kit " + kit + ": " + line);
            }
        }
        for (String line : core.getConfig().getStringList("kits." + kit + ".effects")) {
            String[] s = line.split(":");
            PotionEffectType type = Registry.EFFECT.get(NamespacedKey.minecraft(s[0]));
            if (type != null) p.addPotionEffect(
                    new PotionEffect(type, PotionEffect.INFINITE_DURATION, Integer.parseInt(s[1]) - 1));
        }
        applyLayout(p, kit);
        inv.setHeldItemSlot(0);
    }

    private void give(Player p, ItemStack item) {
        var inv = p.getInventory();
        String type = item.getType().name();
        if (type.endsWith("_HELMET")) inv.setHelmet(item);
        else if (type.endsWith("_CHESTPLATE")) inv.setChestplate(item);
        else if (type.endsWith("_LEGGINGS")) inv.setLeggings(item);
        else if (type.endsWith("_BOOTS")) inv.setBoots(item);
        else if (type.equals("SHIELD")) inv.setItemInOffHand(item);
        else {
            // add one stack at a time so unstackables (potions, soup) fill separate slots
            int left = item.getAmount();
            while (left > 0) {
                ItemStack stack = item.clone();
                stack.setAmount(Math.min(left, item.getMaxStackSize()));
                left -= stack.getAmount();
                inv.addItem(stack);
            }
        }
    }

    private ItemStack parse(String line) {
        String[] s = line.trim().split("\\s+");
        ItemStack item = new ItemStack(Material.valueOf(s[0]), Integer.parseInt(s[1]));
        ItemMeta meta = item.getItemMeta();
        for (int i = 2; i < s.length; i++) {
            String[] kv = s[i].split(":");
            if (kv[0].equals("potion")) {
                ((PotionMeta) meta).setBasePotionType(PotionType.valueOf(kv[1].toUpperCase()));
            } else {
                Enchantment ench = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(kv[0]));
                if (ench == null) throw new IllegalArgumentException(kv[0]);
                meta.addEnchant(ench, Integer.parseInt(kv[1]), true);
            }
        }
        item.setItemMeta(meta);
        return item;
    }
}
