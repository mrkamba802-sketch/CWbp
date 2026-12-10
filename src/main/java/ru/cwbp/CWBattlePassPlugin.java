package ru.cwbp;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;
import ru.cwbp.command.BPCommand;
import ru.cwbp.data.PlayerData;
import ru.cwbp.menu.BattlePassMenu;
import ru.cwbp.placeholder.BattlePassExpansion;
import ru.cwbp.quest.QuestService;
import ru.cwbp.quest.QuestService.QuestType;
import ru.cwbp.storage.SQLiteStorage;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class CWBattlePassPlugin extends JavaPlugin implements Listener {
    private final Map<UUID, PlayerData> profiles = new ConcurrentHashMap<>();
    private SQLiteStorage storage;
    private QuestService quests;
    private BattlePassMenu menus;
    private Runnable expansionCleanup;
    private int saveCounter;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        try {
            storage = new SQLiteStorage(getDataFolder().toPath());
            storage.open();
        } catch (SQLException | IOException exception) {
            getLogger().severe("Could not initialize SQLite: " + exception.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        quests = new QuestService(this);
        menus = new BattlePassMenu(this);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(menus, this);

        BPCommand commandHandler = new BPCommand(this);
        PluginCommand command = getCommand("bp");
        if (command != null) {
            command.setExecutor(commandHandler);
            command.setTabCompleter(commandHandler);
        } else {
            getLogger().severe("Command 'bp' is missing from plugin.yml.");
        }

        if (getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            BattlePassExpansion expansion = new BattlePassExpansion(this);
            if (expansion.register()) {
                expansionCleanup = expansion::unregister;
                getLogger().info("PlaceholderAPI expansion registered: %battle_pass%");
            } else {
                getLogger().warning("Could not register PlaceholderAPI expansion; identifier may already be in use.");
            }
        }

        for (Player player : Bukkit.getOnlinePlayers()) {
            loadPlayer(player);
        }

        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                quests.progress(player, QuestType.PLAY_TIME, "ANY", 1);
            }
            saveCounter++;
            if (saveCounter >= 5) {
                saveDirty();
                saveCounter = 0;
            }
        }, 1200L, 1200L);

        getLogger().info("CW-BattlePass enabled.");
    }

    @Override
    public void onDisable() {
        if (expansionCleanup != null
                && getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            expansionCleanup.run();
            expansionCleanup = null;
        }
        if (storage != null) {
            saveAll();
            storage.close();
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        loadPlayer(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        PlayerData data = profiles.remove(event.getPlayer().getUniqueId());
        if (data != null && data.isDirty()) {
            storage.save(data);
        }
    }

    @EventHandler
    public void onEntityDeath(EntityDeathEvent event) {
        LivingEntity entity = event.getEntity();
        Player killer = entity.getKiller();
        if (killer == null) {
            return;
        }
        if (entity instanceof Player) {
            quests.progress(killer, QuestType.KILL_PLAYER, "ANY", 1);
        } else {
            quests.progress(killer, QuestType.KILL_MOB, entity.getType().name(), 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        ItemStack tool = event.getPlayer().getInventory().getItemInMainHand();
        if (tool.containsEnchantment(Enchantment.SILK_TOUCH)) {
            return;
        }
        Material material = event.getBlock().getType();
        quests.progress(event.getPlayer(), QuestType.MINE_BLOCK, material.name(), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || event.getRecipe() == null) {
            return;
        }

        // A recipe result describes one operation (e.g. 4 torches), not
        // the complete output of a shift-click batch. Measure the actual
        // amount added to the player's inventory and cursor next tick.
        Material craftedMaterial = event.getRecipe().getResult().getType();
        if (craftedMaterial.isAir()) {
            return;
        }
        long before = countPlayerItems(player, craftedMaterial);

        Bukkit.getScheduler().runTask(this, () -> {
            if (!player.isOnline()) {
                return;
            }
            long after = countPlayerItems(player, craftedMaterial);
            long craftedAmount = Math.max(0L, after - before);
            if (craftedAmount > 0L) {
                quests.progress(player, QuestType.CRAFT_ITEM, craftedMaterial.name(),
                        (int) Math.min(Integer.MAX_VALUE, craftedAmount));
            }
        });
    }

    private long countPlayerItems(Player player, Material material) {
        long total = 0L;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == material) {
                total += item.getAmount();
            }
        }

        ItemStack cursor = player.getItemOnCursor();
        if (cursor != null && cursor.getType() == material) {
            total += cursor.getAmount();
        }
        return total;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.CAUGHT_FISH
                || !(event.getCaught() instanceof Item caught)) {
            return;
        }
        quests.progress(event.getPlayer(), QuestType.FISH, caught.getItemStack().getType().name(),
                Math.max(1, caught.getItemStack().getAmount()));
    }

    private void loadPlayer(Player player) {
        PlayerData data = getData(player);
        quests.ensureQuests(player, data);
        saveData(data);
    }

    public PlayerData getData(Player player) {
        return getData(player.getUniqueId(), player.getName());
    }

    public PlayerData getData(UUID uuid, String name) {
        return profiles.computeIfAbsent(uuid, key -> storage.load(key, name));
    }

    public Optional<UUID> findPlayerUuid(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return Optional.of(online.getUniqueId());
        }
        return storage.findUuidByName(name);
    }

    public long getBattleXp(UUID uuid) {
        PlayerData data = profiles.get(uuid);
        return data == null ? storage.getBalance(uuid) : data.getBalance();
    }

    public void addBattleXp(PlayerData data, long amount) {
        if (amount <= 0L) {
            return;
        }
        data.setBalance(safeAdd(data.getBalance(), amount));
        data.setTotalEarned(safeAdd(data.getTotalEarned(), amount));
        data.markDirty();
    }

    public boolean takeBattleXp(PlayerData data, long amount) {
        if (amount <= 0L || data.getBalance() < amount) {
            return false;
        }
        data.setBalance(data.getBalance() - amount);
        data.markDirty();
        return true;
    }

    public void setBattleXp(PlayerData data, long amount) {
        data.setBalance(amount);
        data.setTotalEarned(amount);
        data.markDirty();
    }

    public void saveData(PlayerData data) {
        storage.save(data);
    }

    public void saveDirty() {
        for (PlayerData data : profiles.values()) {
            if (data.isDirty()) {
                storage.save(data);
            }
        }
    }

    public void saveAll() {
        for (PlayerData data : profiles.values()) {
            storage.save(data);
        }
    }

    public void wipeSeason() {
        storage.wipe();
        profiles.clear();
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerData data = getData(player);
            data.resetSeason();
            quests.ensureQuests(player, data);
            saveData(data);
        }
    }

    public void reloadPluginConfig() {
        reloadConfig();
        quests.reload();
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerData data = getData(player);
            quests.ensureQuests(player, data);
            saveData(data);
        }
    }

    public QuestService getQuests() {
        return quests;
    }

    public BattlePassMenu getMenus() {
        return menus;
    }

    public SQLiteStorage getStorage() {
        return storage;
    }

    public static String color(String input) {
        return org.bukkit.ChatColor.translateAlternateColorCodes('&', input == null ? "" : input);
    }

    private long safeAdd(long first, long second) {
        if (Long.MAX_VALUE - first < second) {
            return Long.MAX_VALUE;
        }
        return first + second;
    }
}
