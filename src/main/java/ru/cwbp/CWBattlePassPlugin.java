package ru.cwbp;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.CraftingInventory;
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

import java.io.File;
import java.lang.reflect.Method;
import java.io.IOException;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class CWBattlePassPlugin extends JavaPlugin implements Listener {
    private final Map<UUID, PlayerData> profiles = new ConcurrentHashMap<>();
    private SQLiteStorage storage;
    private QuestService quests;
    private BattlePassMenu menus;
    private FileConfiguration menuConfig;
    private FileConfiguration messagesConfig;
    private Runnable expansionCleanup;
    private final Map<UUID, Map<Material, CraftSnapshot>> pendingCraftSnapshots = new HashMap<>();
    private final Set<UUID> scheduledCraftSnapshots = new HashSet<>();
    private final Map<UUID, Map<Material, Long>> pendingCraftAmounts = new HashMap<>();
    private final Set<UUID> scheduledCraftProgress = new HashSet<>();
    private boolean paperCraftedEventAvailable;
    private int saveCounter;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        saveResource("menu.yml", false);
        saveResource("messages.yml", false);
        reloadMenuConfig();
        reloadMessages();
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
        registerPaperCraftedItemEvent();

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

    private void registerPaperCraftedItemEvent() {
        try {
            Class<?> rawEventClass = Class.forName(
                    "io.papermc.paper.event.inventory.ItemCraftedEvent", false, getClass().getClassLoader());
            if (!Event.class.isAssignableFrom(rawEventClass)) {
                return;
            }

            Class<? extends Event> eventClass = rawEventClass.asSubclass(Event.class);
            Method getPlayer = rawEventClass.getMethod("getPlayer");
            Method getCraftedItem = rawEventClass.getMethod("getCraftedItem");

            getServer().getPluginManager().registerEvent(eventClass, this, EventPriority.MONITOR,
                    (listener, event) -> {
                        try {
                            Object playerValue = getPlayer.invoke(event);
                            Object itemValue = getCraftedItem.invoke(event);
                            if (playerValue instanceof Player player && itemValue instanceof ItemStack item
                                    && !item.getType().isAir() && item.getAmount() > 0) {
                                queueCraftProgress(player, item.getType(), item.getAmount());
                            }
                        } catch (ReflectiveOperationException exception) {
                            getLogger().warning("Could not read Paper ItemCraftedEvent: "
                                    + exception.getMessage());
                        }
                    }, this, true);

            paperCraftedEventAvailable = true;
            getLogger().info("Using Paper ItemCraftedEvent for accurate crafting quest progress.");
        } catch (ClassNotFoundException exception) {
            paperCraftedEventAvailable = false;
            getLogger().info("Using legacy crafting-matrix tracking for crafting quest progress.");
        } catch (ReflectiveOperationException | IllegalArgumentException exception) {
            paperCraftedEventAvailable = false;
            getLogger().warning("Could not register Paper ItemCraftedEvent; using legacy crafting tracking: "
                    + exception.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (paperCraftedEventAvailable
                || !(event.getWhoClicked() instanceof Player player)
                || event.getRecipe() == null) {
            return;
        }

        // Older Paper versions do not expose ItemCraftedEvent. Compare the
        // crafting matrix before/after the click so shift-click batches are
        // counted even when the result never enters the player's inventory.
        ItemStack result = event.getCurrentItem();
        if (result == null || result.getType().isAir() || result.getAmount() <= 0) {
            result = event.getRecipe().getResult();
        }
        if (result == null || result.getType().isAir() || result.getAmount() <= 0) {
            return;
        }

        CraftingInventory craftingInventory = event.getInventory();
        UUID playerId = player.getUniqueId();
        Map<Material, CraftSnapshot> snapshots = pendingCraftSnapshots.computeIfAbsent(
                playerId, ignored -> new HashMap<>());
        snapshots.putIfAbsent(result.getType(), new CraftSnapshot(
                craftingInventory, copyMatrix(craftingInventory.getMatrix()),
                result.getAmount(), event.isShiftClick()));

        if (scheduledCraftSnapshots.add(playerId)) {
            Bukkit.getScheduler().runTask(this, () -> {
                scheduledCraftSnapshots.remove(playerId);
                Map<Material, CraftSnapshot> before = pendingCraftSnapshots.remove(playerId);
                if (before == null || !player.isOnline()) {
                    return;
                }

                for (Map.Entry<Material, CraftSnapshot> entry : before.entrySet()) {
                    int craftOperations = countCraftOperations(entry.getValue());
                    if (craftOperations <= 0) {
                        continue;
                    }
                    long craftedAmount = (long) craftOperations * entry.getValue().resultAmount();
                    queueCraftProgress(player, entry.getKey(), craftedAmount);
                }
            });
        }
    }

    private ItemStack[] copyMatrix(ItemStack[] matrix) {
        ItemStack[] copy = new ItemStack[matrix.length];
        for (int index = 0; index < matrix.length; index++) {
            copy[index] = matrix[index] == null ? null : matrix[index].clone();
        }
        return copy;
    }

    private int countCraftOperations(CraftSnapshot snapshot) {
        ItemStack[] before = snapshot.beforeMatrix();
        ItemStack[] after = snapshot.inventory().getMatrix();
        int operations = Integer.MAX_VALUE;
        boolean foundIngredient = false;

        for (int index = 0; index < before.length; index++) {
            ItemStack ingredient = before[index];
            if (ingredient == null || ingredient.getType().isAir()) {
                continue;
            }

            foundIngredient = true;
            ItemStack remainder = index < after.length ? after[index] : null;
            int consumed;
            if (remainder == null || remainder.getType().isAir()
                    || remainder.getType() != ingredient.getType()) {
                // Includes crafting ingredients replaced by container remainders.
                consumed = ingredient.getAmount();
            } else {
                consumed = Math.max(0, ingredient.getAmount() - remainder.getAmount());
            }

            if (consumed <= 0) {
                return 0;
            }
            operations = Math.min(operations, consumed);
        }

        if (!foundIngredient || operations == Integer.MAX_VALUE) {
            return 0;
        }
        return snapshot.shiftClick() ? operations : Math.min(1, operations);
    }

    private void queueCraftProgress(Player player, Material material, long amount) {
        if (amount <= 0L || material.isAir()) {
            return;
        }

        UUID playerId = player.getUniqueId();
        Map<Material, Long> totals = pendingCraftAmounts.computeIfAbsent(
                playerId, ignored -> new HashMap<>());
        totals.merge(material, amount,
                (current, added) -> Long.MAX_VALUE - current < added ? Long.MAX_VALUE : current + added);

        if (scheduledCraftProgress.add(playerId)) {
            Bukkit.getScheduler().runTask(this, () -> {
                scheduledCraftProgress.remove(playerId);
                Map<Material, Long> crafted = pendingCraftAmounts.remove(playerId);
                if (crafted == null || !player.isOnline()) {
                    return;
                }

                for (Map.Entry<Material, Long> entry : crafted.entrySet()) {
                    quests.progress(player, QuestType.CRAFT_ITEM, entry.getKey().name(),
                            (int) Math.min(Integer.MAX_VALUE, entry.getValue()));
                }
            });
        }
    }

    private record CraftSnapshot(CraftingInventory inventory, ItemStack[] beforeMatrix,
                                 int resultAmount, boolean shiftClick) {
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
        reloadMenuConfig();
        reloadMessages();
        quests.reload();
        for (Player player : Bukkit.getOnlinePlayers()) {
            PlayerData data = getData(player);
            quests.ensureQuests(player, data);
            saveData(data);
        }
    }

    public void reloadMenuConfig() {
        File file = new File(getDataFolder(), "menu.yml");
        menuConfig = YamlConfiguration.loadConfiguration(file);
        migrateMenuConfig(file);
    }

    private void migrateMenuConfig(File file) {
        int configVersion = menuConfig.getInt("menu.config-version", 0);
        if (configVersion >= 5) {
            return;
        }

        if (configVersion < 2) {
            // Migrate the original six-row layout to the compact five-row layout.
            if (menuConfig.getInt("menu.main.size", 54) == 54) {
                menuConfig.set("menu.main.size", 45);
            }
            if (menuConfig.getInt("menu.main.slots.header", 4) == 4) {
                menuConfig.set("menu.main.slots.header", -1);
            }
            if (menuConfig.getInt("menu.main.slots.balance", 49) == 49) {
                menuConfig.set("menu.main.slots.balance", -1);
            }
            if (menuConfig.getInt("menu.main.slots.previous", 45) == 45) {
                menuConfig.set("menu.main.slots.previous", 36);
            }
            if (menuConfig.getInt("menu.main.slots.quests", 51) == 51) {
                menuConfig.set("menu.main.slots.quests", 40);
            }
            if (menuConfig.getInt("menu.main.slots.next", 53) == 53) {
                menuConfig.set("menu.main.slots.next", 44);
            }
            if ("&8✦ &bБоевой пропуск &8| &fСтраница {page}".equals(
                    menuConfig.getString("menu.main.title"))) {
                menuConfig.set("menu.main.title", "&8✦ &bБоевой пропуск");
            }
        }

        // Version 3: add the requested alternating border and remove the three
        // standalone quest timer icons. Timers remain in the quest header lore.
        menuConfig.set("menu.main.border.enabled", true);
        if (!menuConfig.contains("menu.main.border.material")) {
            menuConfig.set("menu.main.border.material", "LIGHT_BLUE_STAINED_GLASS_PANE");
        }
        if (!menuConfig.contains("menu.main.border.alternate-material")) {
            menuConfig.set("menu.main.border.alternate-material", "LIME_STAINED_GLASS_PANE");
        }
        if (!menuConfig.contains("menu.main.border.name")) {
            menuConfig.set("menu.main.border.name", " ");
        }

        menuConfig.set("menu.quests.slots.standard-timer", null);
        menuConfig.set("menu.quests.slots.medium-timer", null);
        menuConfig.set("menu.quests.slots.premium-timer", null);
        menuConfig.set("menu.items.standard-timer", null);
        menuConfig.set("menu.items.medium-timer", null);
        menuConfig.set("menu.items.premium-timer", null);
        if (configVersion < 4) {
            // New quest rows: standard pair + pane + pair; medium triple;
            // premium pair + pane + pair. Keep any custom slot arrangement.
            if (menuConfig.getIntegerList("menu.quests.slots.standard")
                    .equals(java.util.List.of(10, 12, 14, 16))) {
                menuConfig.set("menu.quests.slots.standard", java.util.List.of(10, 11, 13, 14));
            }
            if (menuConfig.getIntegerList("menu.quests.slots.medium")
                    .equals(java.util.List.of(20, 22, 24))) {
                menuConfig.set("menu.quests.slots.medium", java.util.List.of(20, 21, 22));
            }
            if (menuConfig.getIntegerList("menu.quests.slots.premium")
                    .equals(java.util.List.of(28, 30, 32, 34))) {
                menuConfig.set("menu.quests.slots.premium", java.util.List.of(28, 29, 31, 32));
            }

            menuConfig.set("menu.quests.slots.standard-heading", null);
            menuConfig.set("menu.quests.slots.medium-heading", null);
            menuConfig.set("menu.quests.slots.premium-heading", null);
            menuConfig.set("menu.items.standard-heading", null);
            menuConfig.set("menu.items.medium-heading", null);
            menuConfig.set("menu.items.premium-heading", null);
        }

        if (configVersion < 5) {
            // Exact requested 9-slot layout for the three quest categories.
            if (menuConfig.getIntegerList("menu.quests.slots.standard")
                    .equals(java.util.List.of(10, 11, 13, 14))) {
                menuConfig.set("menu.quests.slots.standard", java.util.List.of(11, 12, 14, 15));
            }
            if (menuConfig.getIntegerList("menu.quests.slots.medium")
                    .equals(java.util.List.of(20, 21, 22))) {
                menuConfig.set("menu.quests.slots.medium", java.util.List.of(21, 22, 23));
            }
            if (menuConfig.getIntegerList("menu.quests.slots.premium")
                    .equals(java.util.List.of(28, 29, 31, 32))) {
                menuConfig.set("menu.quests.slots.premium", java.util.List.of(29, 30, 32, 33));
            }
            if (!menuConfig.contains("menu.quests.slots.premium-heading")) {
                menuConfig.set("menu.quests.slots.premium-heading", 31);
            }
        }

        menuConfig.set("menu.config-version", 5);

        try {
            menuConfig.save(file);
            getLogger().info("Migrated menu.yml to layout version 5.");
        } catch (IOException exception) {
            getLogger().warning("Could not save migrated menu.yml: " + exception.getMessage());
        }
    }

    public void reloadMessages() {
        File file = new File(getDataFolder(), "messages.yml");
        messagesConfig = YamlConfiguration.loadConfiguration(file);
        if (!messagesConfig.contains("messages.reward.first-requires-xp")) {
            messagesConfig.set("messages.reward.first-requires-xp", java.util.List.of(
                    "{prefix}&cДля первой обычной и премиум-награды нужно минимум &e{required} Боевого опыта&c. "
                            + "Твой баланс: &f{balance}&c."
            ));
            try {
                messagesConfig.save(file);
            } catch (IOException exception) {
                getLogger().warning("Could not add first-reward message to messages.yml: "
                        + exception.getMessage());
            }
        }
    }

    public void sendMessage(CommandSender recipient, String path) {
        sendMessage(recipient, path, Map.of());
    }

    public void sendMessage(CommandSender recipient, String path, Map<String, String> placeholders) {
        if (messagesConfig == null) {
            recipient.sendMessage(color("&cСообщения CW-BattlePass ещё не загружены."));
            return;
        }

        String configPath = "messages." + path;
        java.util.List<String> lines = messagesConfig.getStringList(configPath);
        if (lines.isEmpty()) {
            String singleLine = messagesConfig.getString(configPath);
            if (singleLine == null || singleLine.isBlank()) {
                getLogger().warning("Missing message in messages.yml: " + configPath);
                return;
            }
            lines = java.util.List.of(singleLine);
        }

        String prefix = messagesConfig.getString("prefix", "");
        for (String line : lines) {
            String rendered = line.replace("{prefix}", prefix);
            for (Map.Entry<String, String> entry : placeholders.entrySet()) {
                rendered = rendered.replace("{" + entry.getKey() + "}",
                        entry.getValue() == null ? "" : entry.getValue());
            }
            recipient.sendMessage(color(rendered));
        }
    }

    public FileConfiguration getMenuConfig() {
        return menuConfig;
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