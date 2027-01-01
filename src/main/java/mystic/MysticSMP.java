package mystic;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.*;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import java.util.*;

public class MysticSMP extends JavaPlugin implements Listener {

    enum Tier {
        WOOD(4), STONE(5), COPPER(5.5), IRON(6), GOLD(6.5), DIAMOND(7), NETHERITE(8),
        COAL(5), REDSTONE(6), LAPIS(6), QUARTZ(6.5), EMERALD(7), MYTHRIL(9);
        final double damage;
        Tier(double d) { damage = d; }
    }
    enum Power { FLAME, FROST, WIND, HEALER }

    private NamespacedKey discKey, powerKey, bossKey;
    private final Set<UUID> flying = new HashSet<>();
    private final Map<UUID, Long> cooldowns = new HashMap<>();

    @Override
    public void onEnable() {
        discKey = new NamespacedKey(this, "disc");
        powerKey = new NamespacedKey(this, "power");
        bossKey = new NamespacedKey(this, "boss");
        getServer().getPluginManager().registerEvents(this, this);
        addRecipes();
    }

    // ---------- Throwing discs ----------
    private ItemStack disc(Tier t) {
        ItemStack item = new ItemStack(Material.MUSIC_DISC_11);
        ItemMeta meta = item.getItemMeta();
        String name = t.name().charAt(0) + t.name().substring(1).toLowerCase();
        meta.setDisplayName(ChatColor.AQUA + name + " Throwing Disc");
        meta.setLore(List.of(ChatColor.GRAY + "Damage: " + t.damage, ChatColor.GRAY + "Right-click to throw"));
        meta.getPersistentDataContainer().set(discKey, PersistentDataType.STRING, t.name());
        meta.setItemModel(new NamespacedKey("mystic", "disc_" + t.name().toLowerCase()));
        item.setItemMeta(meta);
        return item;
    }

    private void addRecipes() {
        for (Tier t : Tier.values()) {
            if (t == Tier.NETHERITE || t == Tier.MYTHRIL) continue; // Mythril recipe is in MysticWorlds
            ShapedRecipe r = new ShapedRecipe(new NamespacedKey(this, "disc_" + t.name().toLowerCase()), disc(t));
            r.shape(" X ", "X X", " X ");
            r.setIngredient('X', switch (t) {
                case WOOD -> new RecipeChoice.MaterialChoice(Tag.PLANKS);
                case STONE -> new RecipeChoice.MaterialChoice(Material.COBBLESTONE);
                case COPPER -> new RecipeChoice.MaterialChoice(Material.COPPER_INGOT);
                case IRON -> new RecipeChoice.MaterialChoice(Material.IRON_INGOT);
                case GOLD -> new RecipeChoice.MaterialChoice(Material.GOLD_INGOT);
                case COAL -> new RecipeChoice.MaterialChoice(Material.COAL);
                case REDSTONE -> new RecipeChoice.MaterialChoice(Material.REDSTONE);
                case LAPIS -> new RecipeChoice.MaterialChoice(Material.LAPIS_LAZULI);
                case QUARTZ -> new RecipeChoice.MaterialChoice(Material.QUARTZ);
                case EMERALD -> new RecipeChoice.MaterialChoice(Material.EMERALD);
                default -> new RecipeChoice.MaterialChoice(Material.DIAMOND);
            });
            Bukkit.addRecipe(r);
        }
        Bukkit.addRecipe(new SmithingTransformRecipe(new NamespacedKey(this, "disc_netherite"), disc(Tier.NETHERITE),
                new RecipeChoice.MaterialChoice(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE),
                new RecipeChoice.ExactChoice(disc(Tier.DIAMOND)),
                new RecipeChoice.MaterialChoice(Material.NETHERITE_INGOT)));
    }

    @EventHandler
    public void onThrow(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = e.getItem();
        if (item == null || !item.hasItemMeta()) return;
        String id = item.getItemMeta().getPersistentDataContainer().get(discKey, PersistentDataType.STRING);
        if (id == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!flying.add(p.getUniqueId())) return; // one disc in the air at a time
        fly(p, item.clone(), Tier.valueOf(id));
    }

    private void fly(Player p, ItemStack look, Tier tier) {
        ItemDisplay display = p.getWorld().spawn(p.getEyeLocation(), ItemDisplay.class, d -> {
            d.setItemStack(look);
            d.setPersistent(false);
        });
        new BukkitRunnable() {
            Vector velocity = p.getEyeLocation().getDirection();
            final Set<UUID> hit = new HashSet<>();
            int ticks;

            public void run() {
                ticks++;
                Location at = display.getLocation();
                boolean returning = ticks > 16;
                if (!p.isOnline() || p.isDead() || !p.getWorld().equals(at.getWorld()) || ticks > 100) { end(); return; }
                if (returning) {
                    Vector home = p.getEyeLocation().toVector().subtract(at.toVector());
                    if (home.length() < 1.5) { end(); return; }
                    velocity = home.normalize().multiply(1.2);
                } else {
                    RayTraceResult wall = at.getWorld().rayTraceBlocks(at, velocity.clone().normalize(), velocity.length(), FluidCollisionMode.NEVER, true);
                    if (wall != null && wall.getHitBlockFace() != null) {
                        Vector n = wall.getHitBlockFace().getDirection();
                        velocity.subtract(n.clone().multiply(2 * velocity.dot(n))); // ricochet
                    }
                }
                display.teleport(at.clone().add(velocity));
                for (Entity en : display.getNearbyEntities(0.8, 0.8, 0.8)) {
                    if (!(en instanceof LivingEntity target) || en instanceof Player || en instanceof ArmorStand
                            || en instanceof Villager || (en instanceof Tameable pet && pet.isTamed())) continue;
                    if (hit.add(en.getUniqueId())) target.damage(tier.damage, p);
                }
            }

            private void end() {
                display.remove();
                flying.remove(p.getUniqueId());
                cancel();
            }
        }.runTaskTimer(this, 1, 1);
    }

    // ---------- No PvP ----------
    @EventHandler(ignoreCancelled = true)
    public void onPvp(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Entity source = e.getDamageSource().getCausingEntity();
        if (source == null) source = e.getDamager();
        if (source instanceof Tameable pet && pet.getOwner() instanceof Player owner) source = Bukkit.getPlayer(owner.getUniqueId());
        if (source instanceof Player attacker && !attacker.equals(victim)) e.setCancelled(true);
    }

    @EventHandler
    public void onSplash(PotionSplashEvent e) {
        if (!(e.getPotion().getShooter() instanceof Player thrower)) return;
        boolean harmful = e.getPotion().getEffects().stream()
                .anyMatch(f -> f.getType().getCategory() == PotionEffectTypeCategory.HARMFUL);
        if (!harmful) return;
        for (LivingEntity le : e.getAffectedEntities())
            if (le instanceof Player && !le.equals(thrower)) e.setIntensity(le, 0);
    }

    // ---------- Powers ----------
    private Power powerOf(Player p) {
        String s = p.getPersistentDataContainer().get(powerKey, PersistentDataType.STRING);
        if (s != null) return Power.valueOf(s);
        Power power = Power.values()[new Random().nextInt(Power.values().length)];
        p.getPersistentDataContainer().set(powerKey, PersistentDataType.STRING, power.name());
        return power;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        e.getPlayer().sendMessage(ChatColor.LIGHT_PURPLE + "Your mystic power: " + powerOf(e.getPlayer()) + " (use /power)");
    }

    private void usePower(Player p) {
        long now = System.currentTimeMillis();
        long ready = cooldowns.getOrDefault(p.getUniqueId(), 0L);
        if (now < ready) { p.sendMessage("Recharging: " + ((ready - now) / 1000 + 1) + "s"); return; }
        cooldowns.put(p.getUniqueId(), now + 30_000);
        Power power = powerOf(p);
        for (Entity en : p.getNearbyEntities(8, 4, 8)) {
            if (en instanceof Monster m) {
                if (power == Power.FLAME) { m.setFireTicks(100); m.damage(6, p); }
                if (power == Power.FROST) m.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 160, 3));
                if (power == Power.WIND) m.setVelocity(m.getLocation().toVector().subtract(p.getLocation().toVector()).normalize().multiply(1.5).setY(0.6));
            }
            if (power == Power.HEALER && en instanceof Player ally)
                ally.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 160, 1));
        }
        if (power == Power.HEALER) p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 160, 1));
        p.getWorld().spawnParticle(Particle.END_ROD, p.getLocation().add(0, 1, 0), 80, 1, 1, 1, 0.2);
    }

    // ---------- Realms ----------
    private World realm(String name) {
        World w = Bukkit.getWorld("mystic_" + name);
        if (w != null) return w;
        w = Bukkit.createWorld(new WorldCreator("mystic_" + name));
        w.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
        w.setTime(name.equals("fae") ? 12500 : 18000); // fae = endless sunset, shadow = endless night
        return w;
    }

    private void travel(Player p, String where) {
        World w = where.equals("home") ? Bukkit.getWorlds().get(0) : realm(where);
        List<Player> party = new ArrayList<>(List.of(p));
        for (Entity en : p.getNearbyEntities(8, 8, 8)) if (en instanceof Player ally) party.add(ally);
        for (Player member : party) member.teleport(w.getSpawnLocation());
    }

    // ---------- Team boss ----------
    private long bossReady;
    private UUID bossId;

    private void summonBoss(Player p) {
        Entity old = bossId == null ? null : Bukkit.getEntity(bossId);
        if (old != null && !old.isDead()) { p.sendMessage("The Hollow King is already alive!"); return; }
        long wait = bossReady - System.currentTimeMillis();
        if (wait > 0) { p.sendMessage("The Hollow King returns in " + (wait / 60000 + 1) + " min"); return; }
        bossReady = System.currentTimeMillis() + 30 * 60_000;
        Bukkit.broadcastMessage(ChatColor.DARK_PURPLE + p.getName() + " summoned the Hollow King!");
        p.getWorld().spawn(p.getLocation().add(5, 0, 0), WitherSkeleton.class, b -> {
            bossId = b.getUniqueId();
            b.getAttribute(Attribute.MAX_HEALTH).setBaseValue(300);
            b.setHealth(300);
            b.getAttribute(Attribute.SCALE).setBaseValue(2);
            b.setCustomName(ChatColor.DARK_PURPLE + "The Hollow King");
            b.setCustomNameVisible(true);
            b.setRemoveWhenFarAway(false);
            b.getPersistentDataContainer().set(bossKey, PersistentDataType.BYTE, (byte) 1);
        });
    }

    @EventHandler
    public void onBossDeath(EntityDeathEvent e) {
        if (!e.getEntity().getPersistentDataContainer().has(bossKey, PersistentDataType.BYTE)) return;
        for (Player p : e.getEntity().getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(e.getEntity().getLocation()) > 2500) continue;
            p.getInventory().addItem(new ItemStack(Material.DIAMOND, 5)).values()
                    .forEach(left -> p.getWorld().dropItem(p.getLocation(), left));
            p.giveExp(500);
            p.sendMessage(ChatColor.GOLD + "Your team defeated the Hollow King!");
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        switch (cmd.getName()) {
            case "power" -> usePower(p);
            case "boss" -> summonBoss(p);
            case "realm" -> {
                if (args.length != 1 || !List.of("fae", "shadow", "home").contains(args[0])) return false;
                travel(p, args[0]);
            }
        }
        return true;
    }
}
