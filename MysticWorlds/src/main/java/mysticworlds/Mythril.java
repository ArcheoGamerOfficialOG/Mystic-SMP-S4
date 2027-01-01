package mysticworlds;

import org.bukkit.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.generator.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import java.util.*;

public class Mythril implements Listener {
    private final NamespacedKey key;
    private final BlockData ore = Bukkit.createBlockData("minecraft:brown_mushroom_block[north=true,south=true,east=false,west=false,up=false,down=false]");
    private final BlockData block = Bukkit.createBlockData("minecraft:brown_mushroom_block[north=false,south=false,east=true,west=true,up=false,down=false]");
    private final Map<UUID, Long> staffReady = new HashMap<>();

    Mythril(JavaPlugin plugin) {
        key = new NamespacedKey(plugin, "item");
        ShapedRecipe b = new ShapedRecipe(new NamespacedKey(plugin, "mythril_block"), item("mythril_block"));
        b.shape("XXX", "XXX", "XXX");
        b.setIngredient('X', new RecipeChoice.ExactChoice(item("mythril_ingot")));
        Bukkit.addRecipe(b);
        ShapedRecipe blade = new ShapedRecipe(new NamespacedKey(plugin, "mythril_blade"), item("mythril_blade"));
        blade.shape("X", "X", "S");
        blade.setIngredient('X', new RecipeChoice.ExactChoice(item("mythril_ingot")));
        blade.setIngredient('S', Material.STICK);
        Bukkit.addRecipe(blade);
        ShapedRecipe staff = new ShapedRecipe(new NamespacedKey(plugin, "star_staff"), item("star_staff"));
        staff.shape("X", "S", "S");
        staff.setIngredient('X', new RecipeChoice.ExactChoice(item("mythril_block")));
        staff.setIngredient('S', Material.BLAZE_ROD);
        Bukkit.addRecipe(staff);
        ItemStack disc = new ItemStack(Material.MUSIC_DISC_11);
        ItemMeta dm = disc.getItemMeta();
        dm.setDisplayName(ChatColor.AQUA + "Mythril Throwing Disc");
        dm.setItemModel(new NamespacedKey("mystic", "disc_mythril"));
        dm.getPersistentDataContainer().set(new NamespacedKey("mysticsmp", "disc"), PersistentDataType.STRING, "MYTHRIL");
        disc.setItemMeta(dm);
        ShapedRecipe d = new ShapedRecipe(new NamespacedKey(plugin, "disc_mythril"), disc);
        d.shape(" X ", "X X", " X ");
        d.setIngredient('X', new RecipeChoice.ExactChoice(item("mythril_ingot")));
        Bukkit.addRecipe(d);
        Bukkit.addRecipe(new FurnaceRecipe(new NamespacedKey(plugin, "mythril_ingot"), item("mythril_ingot"),
                new RecipeChoice.ExactChoice(item("raw_mythril")), 1f, 200));
    }

    ItemStack item(String id) {
        Material base = switch (id) {
            case "mythril_block" -> Material.BROWN_MUSHROOM_BLOCK;
            case "mythril_blade" -> Material.IRON_SWORD;
            case "star_staff" -> Material.BLAZE_ROD;
            case "raw_mythril" -> Material.PRISMARINE_CRYSTALS;
            default -> Material.PRISMARINE_SHARD;
        };
        ItemStack stack = new ItemStack(base);
        ItemMeta meta = stack.getItemMeta();
        StringBuilder name = new StringBuilder();
        for (String w : id.split("_")) name.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1)).append(' ');
        meta.setDisplayName(ChatColor.AQUA + name.toString().trim());
        meta.setItemModel(new NamespacedKey("mystic", id));
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
        stack.setItemMeta(meta);
        return stack;
    }

    private String idOf(ItemStack s) {
        if (s == null || !s.hasItemMeta()) return null;
        return s.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    BlockPopulator veins() {
        return new BlockPopulator() {
            @Override
            public void populate(WorldInfo info, Random random, int cx, int cz, LimitedRegion region) {
                for (int i = 0; i < 6; i++) {
                    int x = cx * 16 + random.nextInt(16), z = cz * 16 + random.nextInt(16), y = random.nextInt(80) - 40;
                    Material m = region.getType(x, y, z);
                    if (m == Material.STONE || m == Material.DEEPSLATE) region.setBlockData(x, y, z, ore);
                }
            }
        };
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if ("mythril_block".equals(idOf(e.getItemInHand()))) e.getBlock().setBlockData(block, false);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        BlockData data = e.getBlock().getBlockData();
        boolean isOre = data.matches(ore);
        if (!isOre && !data.matches(block)) return;
        e.setDropItems(false);
        if (e.getPlayer().getGameMode() == GameMode.CREATIVE) return;
        String tool = e.getPlayer().getInventory().getItemInMainHand().getType().name();
        if (tool.matches("(IRON|DIAMOND|NETHERITE)_PICKAXE"))
            e.getBlock().getWorld().dropItemNaturally(e.getBlock().getLocation(), item(isOre ? "raw_mythril" : "mythril_block"));
    }

    @EventHandler(ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player p && e.getCause() == EntityDamageByEntityEvent.DamageCause.ENTITY_ATTACK
                && "mythril_blade".equals(idOf(p.getInventory().getItemInMainHand())))
            e.setDamage(e.getDamage() + 4);
    }

    @EventHandler
    public void onStaff(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!"star_staff".equals(idOf(e.getItem()))) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        long now = System.currentTimeMillis();
        if (now < staffReady.getOrDefault(p.getUniqueId(), 0L)) return;
        staffReady.put(p.getUniqueId(), now + 3000);
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection();
        RayTraceResult hit = p.getWorld().rayTrace(eye, dir, 24, FluidCollisionMode.NEVER, true, 0.5, en -> en instanceof Monster);
        double length = hit == null ? 24 : hit.getHitPosition().distance(eye.toVector());
        for (double d = 1; d < length; d += 0.5)
            p.getWorld().spawnParticle(Particle.END_ROD, eye.clone().add(dir.clone().multiply(d)), 1, 0, 0, 0, 0);
        if (hit != null && hit.getHitEntity() instanceof Monster m) m.damage(8, p);
    }
}
