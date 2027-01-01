package mysticworlds;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Biome;
import org.bukkit.block.Chest;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.generator.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.LootTables;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;

public class MysticWorlds extends JavaPlugin implements Listener {

    enum Realm {
        CRYSTAL(Biome.CHERRY_GROVE, Material.AMETHYST_BLOCK, EntityType.RAVAGER, "Crystal Beast", "Crystal Sprite"),
        GLOOM(Biome.DARK_FOREST, Material.MOSSY_STONE_BRICKS, EntityType.WITCH, "Gloom Mother", "Gloom Stalker"),
        FROST(Biome.ICE_SPIKES, Material.PACKED_ICE, EntityType.STRAY, "Frost Warden", "Frost Wraith");

        final Biome biome; final Material block; final EntityType boss; final String bossName, mobName;
        Realm(Biome b, Material m, EntityType e, String bn, String mn) { biome = b; block = m; boss = e; bossName = bn; mobName = mn; }
        String world() { return "mysticworlds_" + name().toLowerCase(); }
    }

    private NamespacedKey bossKey;
    private final Map<Realm, Long> ready = new EnumMap<>(Realm.class);

    @Override
    public void onEnable() {
        bossKey = new NamespacedKey(this, "boss");
        getServer().getPluginManager().registerEvents(this, this);
        Mythril mythril = new Mythril(this);
        getServer().getPluginManager().registerEvents(mythril, this);
        for (Realm r : Realm.values()) {
            World w = Bukkit.getWorld(r.world());
            if (w == null) {
                WorldCreator c = new WorldCreator(r.world());
                c.biomeProvider(new BiomeProvider() {
                    public Biome getBiome(WorldInfo i, int x, int y, int z) { return r.biome; }
                    public List<Biome> getBiomes(WorldInfo i) { return List.of(r.biome); }
                });
                w = c.createWorld();
            }
            w.getPopulators().add(shrine(r));
            w.getPopulators().add(mythril.veins());
        }
    }

    // Small shrine with an altar and a loot chest, about 1 in 80 chunks
    private BlockPopulator shrine(Realm r) {
        return new BlockPopulator() {
            @Override
            public void populate(WorldInfo info, Random random, int cx, int cz, LimitedRegion region) {
                if (random.nextInt(80) != 0) return;
                int x = cx * 16 + 8, z = cz * 16 + 8;
                int y = region.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                if (!region.getType(x, y, z).isSolid()) return;
                for (int dx = -3; dx <= 3; dx++)
                    for (int dz = -3; dz <= 3; dz++) {
                        region.setType(x + dx, y, z + dz, r.block);
                        for (int dy = 1; dy <= 4; dy++) region.setType(x + dx, y + dy, z + dz, Material.AIR);
                        if (Math.abs(dx) == 3 && Math.abs(dz) == 3) {
                            for (int dy = 1; dy <= 3; dy++) region.setType(x + dx, y + dy, z + dz, r.block);
                            region.setType(x + dx, y + 4, z + dz, Material.SEA_LANTERN);
                        }
                    }
                region.setType(x, y + 1, z, Material.LODESTONE);
                region.setType(x + 2, y + 1, z, Material.CHEST);
                if (region.getBlockState(x + 2, y + 1, z) instanceof Chest chest) {
                    chest.setLootTable(LootTables.SIMPLE_DUNGEON.getLootTable());
                    chest.update();
                }
            }
        };
    }

    private Realm realmOf(World w) {
        for (Realm r : Realm.values()) if (r.world().equals(w.getName())) return r;
        return null;
    }

    private void boost(LivingEntity e, String name, double health) {
        e.getAttribute(Attribute.MAX_HEALTH).setBaseValue(health);
        e.setHealth(health);
        e.setCustomName(ChatColor.LIGHT_PURPLE + name);
    }

    @EventHandler
    public void onSpawn(CreatureSpawnEvent e) {
        Realm r = realmOf(e.getLocation().getWorld());
        if (r == null || e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.NATURAL) return;
        if (e.getEntity() instanceof Monster m && Math.random() < 0.25) boost(m, r.mobName, 40);
    }

    // Right-click a shrine altar to summon that realm's boss
    @EventHandler
    public void onAltar(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND
                || e.getClickedBlock().getType() != Material.LODESTONE) return;
        Realm r = realmOf(e.getPlayer().getWorld());
        if (r == null) return;
        e.setCancelled(true);
        long wait = ready.getOrDefault(r, 0L) - System.currentTimeMillis();
        if (wait > 0) { e.getPlayer().sendMessage("The altar rests for " + (wait / 60000 + 1) + " min"); return; }
        ready.put(r, System.currentTimeMillis() + 30 * 60_000);
        LivingEntity boss = (LivingEntity) e.getPlayer().getWorld().spawnEntity(e.getClickedBlock().getLocation().add(0.5, 1, -2), r.boss);
        boost(boss, r.bossName, 250);
        boss.setRemoveWhenFarAway(false);
        boss.getPersistentDataContainer().set(bossKey, PersistentDataType.BYTE, (byte) 1);
    }

    @EventHandler
    public void onBossDeath(EntityDeathEvent e) {
        if (!e.getEntity().getPersistentDataContainer().has(bossKey, PersistentDataType.BYTE)) return;
        for (Player p : e.getEntity().getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(e.getEntity().getLocation()) > 2500) continue;
            p.getInventory().addItem(new ItemStack(Material.DIAMOND, 5)).values()
                    .forEach(left -> p.getWorld().dropItem(p.getLocation(), left));
            p.giveExp(500);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        if (args.length != 1) return false;
        World w = null;
        if (args[0].equalsIgnoreCase("home")) w = Bukkit.getWorlds().get(0);
        else for (Realm r : Realm.values()) if (r.name().equalsIgnoreCase(args[0])) w = Bukkit.getWorld(r.world());
        if (w == null) return false;
        p.teleport(w.getSpawnLocation());
        return true;
    }
}
