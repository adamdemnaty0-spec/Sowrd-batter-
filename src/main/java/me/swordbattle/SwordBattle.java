package me.swordbattle;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.*;

public final class SwordBattle extends JavaPlugin implements Listener, CommandExecutor {

    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("swords")).setExecutor(this);
        getLogger().info("SwordBattle has been enabled!");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("swordbattle.admin")) {
            sender.sendMessage(ChatColor.RED + "You don't have permission to use this command.");
            return true;
        }

        if (args.length < 2) {
            sender.sendMessage(ChatColor.RED + "Usage: /swords <give|list> <speed|stun|dash>");
            return true;
        }

        if (args[0].equalsIgnoreCase("give")) {
            if (!(sender instanceof Player)) {
                sender.sendMessage(ChatColor.RED + "Only players can receive swords.");
                return true;
            }

            Player player = (Player) sender;
            String type = args[1].toLowerCase();
            ItemStack sword = null;

            switch (type) {
                case "speed":
                    sword = getSword(Material.DIAMOND_SWORD, ChatColor.AQUA + "Speed Sword", "Right-click to gain speed!");
                    break;
                case "stun":
                    sword = getSword(Material.IRON_SWORD, ChatColor.YELLOW + "Stun Sword", "Hit enemies to paralyze them!");
                    break;
                case "dash":
                    sword = getSword(Material.GOLDEN_SWORD, ChatColor.LIGHT_PURPLE + "Dash Sword", "Right-click to dash forward!");
                    break;
                default:
                    sender.sendMessage(ChatColor.RED + "Unknown sword type. Use speed, stun, or dash.");
                    return true;
            }

            player.getInventory().addItem(sword);
            player.sendMessage(ChatColor.GREEN + "Gave you " + type + " sword!");
            return true;
        }

        return false;
    }

    private ItemStack getSword(Material material, String name, String loreLine) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            meta.setLore(Collections.singletonList(loreLine));
            item.setItemMeta(meta);
        }
        return item;
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }

        ItemStack item = event.getItem();
        if (item == null || !item.hasItemMeta()) return;

        Player player = event.getPlayer();
        String displayName = item.getItemMeta().getDisplayName();

        FileConfiguration config = getConfig();

        // SPEED SWORD
        if (displayName.equals(ChatColor.AQUA + "Speed Sword")) {
            if (isOnCooldown(player.getUniqueId(), "speed", config.getLong("cooldowns.speed"))) {
                return;
            }

            int duration = config.getInt("durations.speed-seconds", 6) * 20;
            int amp = config.getInt("speed-amplifier", 1) - 1;

            player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, duration, Math.max(0, amp)));
            player.sendMessage(ChatColor.AQUA + "Speed boost activated!");
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
            setCooldown(player.getUniqueId(), "speed");
        }
        // DASH SWORD
        else if (displayName.equals(ChatColor.LIGHT_PURPLE + "Dash Sword")) {
            if (isOnCooldown(player.getUniqueId(), "dash", config.getLong("cooldowns.dash"))) {
                return;
            }

            Vector velocity = player.getLocation().getDirection().normalize().multiply(2.2); // ~5 blocks forward velocity
            player.setVelocity(velocity);
            player.sendMessage(ChatColor.LIGHT_PURPLE + "Dash!");
            player.playSound(player.getLocation(), Sound.ENTITY_ENDER_DRAGON_FLAP, 1f, 1.5f);
            setCooldown(player.getUniqueId(), "dash");
        }
    }

    @EventHandler
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player)) return;
        Player attacker = (Player) event.getDamager();
        ItemStack item = attacker.getInventory().getItemInMainHand();

        if (item.hasItemMeta() && item.getItemMeta().getDisplayName().equals(ChatColor.YELLOW + "Stun Sword")) {
            if (event.getEntity() instanceof LivingEntity) {
                FileConfiguration config = getConfig();
                UUID attackerId = attacker.getUniqueId();

                if (isOnCooldown(attackerId, "stun", config.getLong("cooldowns.stun"))) {
                    return;
                }

                LivingEntity target = (LivingEntity) event.getEntity();
                int stunSeconds = config.getInt("durations.stun-seconds", 4);

                // Apply Slowness and Jump Boost (freeze effect)
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, stunSeconds * 20, 255));
                target.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, stunSeconds * 20, 128));

                attacker.sendMessage(ChatColor.YELLOW + "Stunned " + target.getName() + " for " + stunSeconds + " seconds!");
                target.sendMessage(ChatColor.RED + "You have been stunned!");
                attacker.playSound(attacker.getLocation(), Sound.BLOCK_ANVIL_LAND, 1f, 0.5f);
                target.getWorld().strikeLightningEffect(target.getLocation());

                setCooldown(attackerId, "stun");
            }
        }
    }

    private boolean isOnCooldown(UUID playerId, String key, long cooldownSeconds) {
        if (cooldownSeconds <= 0) return false;
        long now = System.currentTimeMillis() / 1000;
        Map<String, Long> userCooldowns = cooldowns.getOrDefault(playerId, new HashMap<>());
        long lastUse = userCooldowns.getOrDefault(key, 0L);

        if (now - lastUse < cooldownSeconds) {
            Bukkit.getPlayer(playerId).sendMessage(ChatColor.RED + "You must wait " + (cooldownSeconds - (now - lastUse)) + " seconds before using this again.");
            return true;
        }

        return false;
    }

    private void setCooldown(UUID playerId, String key) {
        cooldowns.computeIfAbsent(playerId, k -> new HashMap<>()).put(key, System.currentTimeMillis() / 1000);
    }
}
