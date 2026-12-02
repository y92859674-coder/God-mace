package dev.godmace;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class GodMace extends JavaPlugin implements Listener {

    private static final int MAX_LEVEL = 10;
    private static final long DASH_COOLDOWN_MS = 3000;
    private static final double BONUS_HEALTH = 40.0; // 20 hearts

    private final MiniMessage mm = MiniMessage.miniMessage();
    private final Map<UUID, Long> dashCooldown = new HashMap<>();
    private NamespacedKey levelKey;
    private NamespacedKey healthKey;

    @Override
    public void onEnable() {
        levelKey = new NamespacedKey(this, "level");
        healthKey = new NamespacedKey(this, "bonus_health");
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, this::tickPerks, 20L, 20L);
    }

    @Override
    public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            removeHealth(p);
        }
    }

    private Component text(String s) {
        return mm.deserialize("<!italic>" + s);
    }

    private int level(ItemStack item) {
        if (item == null || item.getType() != Material.MACE || !item.hasItemMeta()) return -1;
        Integer v = item.getItemMeta().getPersistentDataContainer().get(levelKey, PersistentDataType.INTEGER);
        return v == null ? -1 : v;
    }

    private void render(ItemStack item, int level) {
        item.editMeta(meta -> {
            meta.getPersistentDataContainer().set(levelKey, PersistentDataType.INTEGER, level);
            meta.displayName(text("<rainbow>GODMACE"));

            List<Component> lore = new ArrayList<>();
            lore.add(text("<gold>Level " + level + "/" + MAX_LEVEL));
            lore.add(text("<gray>Kill a player with the mace in order to upgrade it"));
            lore.add(text("<gray>Mace will reset if you die."));
            lore.add(Component.empty());
            lore.add(perk(level, 2, "Dash - right click to use"));
            lore.add(perk(level, 4, "Gain 20 Hearts"));
            lore.add(perk(level, 6, "Automatic Stun Slams"));
            lore.add(perk(level, 8, "Permanent Strength, Speed, Fire Resistance, Resistance"));
            lore.add(perk(level, 10, "Death bans any player you kill"));
            meta.lore(lore);
        });
    }

    private Component perk(int level, int required, String desc) {
        String color = level >= required ? "<green>" : "<dark_gray>";
        return text(color + "Lvl " + required + " - " + desc);
    }

    private ItemStack create(int level) {
        ItemStack item = new ItemStack(Material.MACE);
        render(item, level);
        return item;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        Player target;
        if (args.length > 0) {
            target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage("Player not found.");
                return true;
            }
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            sender.sendMessage("Usage: /godmace <player>");
            return true;
        }
        target.getInventory().addItem(create(0)).values()
                .forEach(left -> target.getWorld().dropItem(target.getLocation(), left));
        sender.sendMessage("Gave GODMACE to " + target.getName());
        return true;
    }

    private int bestLevel(Player p) {
        int best = -1;
        for (ItemStack s : p.getInventory().getContents()) {
            best = Math.max(best, level(s));
        }
        return best;
    }

    private void tickPerks() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            int lvl = bestLevel(p);

            if (lvl >= 4) {
                AttributeInstance hp = p.getAttribute(Attribute.MAX_HEALTH);
                if (hp != null && hp.getModifier(healthKey) == null) {
                    hp.addModifier(new AttributeModifier(healthKey, BONUS_HEALTH,
                            AttributeModifier.Operation.ADD_NUMBER));
                }
            } else {
                removeHealth(p);
            }

            if (lvl >= 8) {
                int dur = 60;
                p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, dur, 0, true, false, true));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, dur, 0, true, false, true));
                p.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, dur, 0, true, false, true));
                p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, dur, 0, true, false, true));
            }
        }
    }

    private void removeHealth(Player p) {
        AttributeInstance hp = p.getAttribute(Attribute.MAX_HEALTH);
        if (hp == null || hp.getModifier(healthKey) == null) return;
        hp.removeModifier(healthKey);
        if (p.getHealth() > hp.getValue()) p.setHealth(hp.getValue());
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        int lvl = level(e.getItem());
        if (lvl < 2) return;

        Player p = e.getPlayer();
        long now = System.currentTimeMillis();
        long last = dashCooldown.getOrDefault(p.getUniqueId(), 0L);
        if (now - last < DASH_COOLDOWN_MS) {
            long left = (DASH_COOLDOWN_MS - (now - last) + 999) / 1000;
            p.sendActionBar(mm.deserialize("<red>Dash cooldown: " + left + "s"));
            return;
        }
        dashCooldown.put(p.getUniqueId(), now);

        Vector dir = p.getLocation().getDirection().normalize().multiply(1.8);
        dir.setY(Math.max(dir.getY(), 0.25));
        p.setVelocity(dir);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_BREEZE_WIND_BURST, 1f, 1f);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p)) return;
        if (!(e.getEntity() instanceof LivingEntity target)) return;
        if (level(p.getInventory().getItemInMainHand()) < 6) return;
        if (p.getFallDistance() <= 1.5f) return;

        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 6));
        target.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, 60, 3));
        target.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 60, 1));
        target.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 60, 128));
        target.getWorld().playSound(target.getLocation(), Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1f, 1f);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        Player killer = victim.getKiller();

        if (killer != null && killer != victim) {
            ItemStack held = killer.getInventory().getItemInMainHand();
            int lvl = level(held);
            if (lvl >= 0) {
                if (lvl >= MAX_LEVEL) {
                    String name = victim.getName();
                    Bukkit.getScheduler().runTask(this, () -> Bukkit.dispatchCommand(
                            Bukkit.getConsoleSender(), "ban " + name + " Killed by a GODMACE"));
                } else {
                    render(held, lvl + 1);
                    killer.sendMessage(mm.deserialize("<gold>GODMACE reached <yellow>Level " + (lvl + 1) + "</yellow>!"));
                    killer.playSound(killer.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
                }
            }
        }

        for (ItemStack drop : e.getDrops()) {
            if (level(drop) > 0) render(drop, 0);
        }
        if (e.getKeepInventory()) {
            for (ItemStack s : victim.getInventory().getContents()) {
                if (level(s) > 0) render(s, 0);
            }
        }
        removeHealth(victim);
    }
    }
