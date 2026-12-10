package ru.cwbp.menu;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import ru.cwbp.CWBattlePassPlugin;
import ru.cwbp.data.PlayerData;
import ru.cwbp.data.PlayerData.QuestCategory;
import ru.cwbp.data.PlayerData.QuestProgress;
import ru.cwbp.quest.QuestService.QuestDefinition;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class BattlePassMenu implements Listener {
    private enum MenuType {
        MAIN, QUESTS
    }

    private static final int[] DEFAULT_FREE_SLOTS = {10, 11, 12, 13, 14, 15, 16};
    private static final int[] DEFAULT_LEVEL_SLOTS = {19, 20, 21, 22, 23, 24, 25};
    private static final int[] DEFAULT_PREMIUM_SLOTS = {28, 29, 30, 31, 32, 33, 34};
    private static final int[] DEFAULT_STANDARD_SLOTS = {11, 12, 14, 15};
    private static final int[] DEFAULT_MEDIUM_SLOTS = {21, 22, 23};
    private static final int[] DEFAULT_QUEST_PREMIUM_SLOTS = {29, 30, 32, 33};

    private final CWBattlePassPlugin plugin;
    private final NamespacedKey menuItemKey;

    public BattlePassMenu(CWBattlePassPlugin plugin) {
        this.plugin = plugin;
        this.menuItemKey = new NamespacedKey(plugin, "menu_item");
        Bukkit.getScheduler().runTaskTimer(plugin,
                () -> Bukkit.getOnlinePlayers().forEach(this::purgeMenuItems), 1L, 1L);
    }

    /**
     * Remove any tagged GUI item that has escaped into a player's inventory or cursor.
     * The one-tick sweep is a final guard against client-side inventory exploits.
     */
    public void purgeMenuItems(Player player) {
        ItemStack[] contents = player.getInventory().getContents();
        for (int slot = 0; slot < contents.length; slot++) {
            if (isMenuItem(contents[slot])) {
                player.getInventory().setItem(slot, null);
            }
        }
        if (isMenuItem(player.getItemOnCursor())) {
            player.setItemOnCursor(null);
        }
    }

    private boolean isMenuItem(ItemStack item) {
        return item != null && !item.getType().isAir() && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer()
                .has(menuItemKey, PersistentDataType.BYTE);
    }

    public void openMain(Player player, int requestedPage) {
        List<Map<?, ?>> levels = levels();
        int[] freeSlots = slots("main.slots.free", DEFAULT_FREE_SLOTS);
        int[] levelSlots = slots("main.slots.levels", DEFAULT_LEVEL_SLOTS);
        int[] premiumSlots = slots("main.slots.premium", DEFAULT_PREMIUM_SLOTS);
        int pageCapacity = Math.max(1, Math.min(freeSlots.length,
                Math.min(levelSlots.length, premiumSlots.length)));
        int maxPage = Math.max(0, (levels.size() - 1) / pageCapacity);
        int page = Math.max(0, Math.min(requestedPage, maxPage));

        MenuHolder holder = new MenuHolder(MenuType.MAIN, page, pageCapacity,
                freeSlots, levelSlots, premiumSlots);
        String title = menu().getString("main.title",
                "&8✦ &bБоевой пропуск &8| &fСтраница {page}")
                .replace("{page}", Integer.toString(page + 1));
        Inventory inventory = Bukkit.createInventory(holder,
                inventorySize("main.size", 54), CWBattlePassPlugin.color(title));
        holder.setInventory(inventory);
        fillBorder(inventory, "main");

        PlayerData data = plugin.getData(player);
        for (int offset = 0; offset < pageCapacity; offset++) {
            int index = page * pageCapacity + offset;
            if (index >= levels.size()) {
                ItemStack empty = configuredItem("items.empty-reward", Material.GRAY_STAINED_GLASS_PANE,
                        "&7—", List.of(), false, Map.of());
                setItem(inventory, slotAt(freeSlots, offset), empty);
                setItem(inventory, slotAt(levelSlots, offset), empty);
                setItem(inventory, slotAt(premiumSlots, offset), empty);
                continue;
            }

            Map<?, ?> level = levels.get(index);
            int levelNumber = number(level, "level", index + 1);
            long requiredXp = number(level, "xp", 0);
            boolean unlocked = data.getTotalEarned() >= requiredXp;

            Map<?, ?> freeReward = map(level.get("free"));
            Map<?, ?> premiumReward = map(level.get("premium"));
            setItem(inventory, slotAt(freeSlots, offset),
                    rewardTrackItem(player, freeReward, levelNumber, requiredXp, unlocked, false,
                            data.getClaimed(false).contains(levelNumber), index == 0, data.getBalance()));
            setItem(inventory, slotAt(levelSlots, offset),
                    levelItem(levelNumber, requiredXp, unlocked));
            setItem(inventory, slotAt(premiumSlots, offset),
                    rewardTrackItem(player, premiumReward, levelNumber, requiredXp, unlocked, true,
                            data.getClaimed(true).contains(levelNumber), index == 0, data.getBalance()));
        }

        setConfigured(inventory, "main.slots.header",
                configuredItem("items.main-header", Material.NETHER_STAR, "&b✦ &fБОЕВОЙ ПРОПУСК",
                        List.of("&7Текущий уровень: &b{current_level}",
                                "&7Накоплено: &b{total_xp} &7Боевого опыта",
                                "&7Баланс: &e{balance}", "",
                                "&aНажмите на награду, чтобы забрать её."),
                        true, Map.of(
                                "current_level", Integer.toString(currentLevel(data, levels)),
                                "total_xp", Long.toString(data.getTotalEarned()),
                                "balance", Long.toString(data.getBalance()))));
        setConfigured(inventory, "main.slots.previous",
                configuredItem("items.previous", Material.ARROW, "&e← Назад",
                        List.of("&7Предыдущая страница"), false, Map.of()));
        setConfigured(inventory, "main.slots.balance",
                configuredItem("items.balance", Material.SUNFLOWER, "&eВаш баланс",
                        List.of("&7Боевой опыт: &b{balance}",
                                "&7Всего заработано за сезон: &f{total_xp}"),
                        true, Map.of("balance", Long.toString(data.getBalance()),
                                "total_xp", Long.toString(data.getTotalEarned()))));
        setConfigured(inventory, "main.slots.quests",
                configuredItem("items.quests-button", Material.BOOK, "&bЗадания Боевого Пропуска",
                        List.of("&7Открыть все 3 категории заданий",
                                "&7на одной странице."), true, Map.of()));
        setConfigured(inventory, "main.slots.next",
                configuredItem("items.next", Material.ARROW, "&eВперёд →",
                        List.of("&7Следующая страница"), false, Map.of()));

        player.openInventory(inventory);
    }

    public void openQuests(Player player) {
        PlayerData data = plugin.getData(player);
        plugin.getQuests().ensureQuests(player, data);
        plugin.saveData(data);

        MenuHolder holder = new MenuHolder(MenuType.QUESTS, 0, 0,
                new int[0], new int[0], new int[0]);
        Inventory inventory = Bukkit.createInventory(holder,
                inventorySize("quests.size", 54),
                CWBattlePassPlugin.color(menu().getString("quests.title",
                        "&8✦ &bВсе задания Боевого Пропуска")));
        holder.setInventory(inventory);
        fillBorder(inventory, "quests");

        setConfigured(inventory, "quests.slots.header",
                configuredItem("items.quest-header", Material.ENCHANTED_BOOK, "&b✦ &fВАШИ ЗАДАНИЯ",
                        List.of("&7Баланс: &e{balance} Боевого опыта",
                                "&7Всего заработано: &b{total_xp}", "",
                                "&fОбычные: &e{standard_timer}",
                                "&fСредние: &e{medium_timer}",
                                "&fПремиум: &e{premium_timer}"),
                        true, Map.of("balance", Long.toString(data.getBalance()),
                                "total_xp", Long.toString(data.getTotalEarned()),
                                "standard_timer", timer(data, QuestCategory.STANDARD),
                                "medium_timer", timer(data, QuestCategory.MEDIUM),
                                "premium_timer", timer(data, QuestCategory.PREMIUM))));

        setQuestRow(inventory, player, data, QuestCategory.STANDARD,
                slots("quests.slots.standard", DEFAULT_STANDARD_SLOTS));
        setQuestRow(inventory, player, data, QuestCategory.MEDIUM,
                slots("quests.slots.medium", DEFAULT_MEDIUM_SLOTS));
        setQuestRow(inventory, player, data, QuestCategory.PREMIUM,
                slots("quests.slots.premium", DEFAULT_QUEST_PREMIUM_SLOTS));

        setConfigured(inventory, "quests.slots.premium-heading",
                configuredItem("items.premium-heading", Material.PURPLE_STAINED_GLASS_PANE,
                        "&dПРЕМИУМ ЗАДАНИЯ",
                        List.of("&7Премиум-задания доступны с правом cwbp.premium"),
                        false, Map.of()));

        setConfigured(inventory, "quests.slots.back",
                configuredItem("items.back", Material.ARROW, "&e← Вернуться к пропуску",
                        List.of("&7Вернуться к наградам"), false, Map.of()));
        fillQuestEmptySlots(inventory);

        player.openInventory(inventory);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof MenuHolder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        purgeMenuItems(player);
        if (event.getClickedInventory() != event.getView().getTopInventory()) {
            return;
        }

        int slot = event.getRawSlot();
        if (holder.type == MenuType.QUESTS) {
            if (slot == configuredSlot("quests.slots.back", 49,
                    event.getView().getTopInventory().getSize())) {
                openMain(player, 0);
            }
            return;
        }

        if (slot == configuredSlot("main.slots.previous", 45,
                event.getView().getTopInventory().getSize())) {
            openMain(player, holder.page - 1);
            return;
        }
        if (slot == configuredSlot("main.slots.next", 53,
                event.getView().getTopInventory().getSize())) {
            openMain(player, holder.page + 1);
            return;
        }
        if (slot == configuredSlot("main.slots.quests", 51,
                event.getView().getTopInventory().getSize())) {
            openQuests(player);
            return;
        }

        int freeOffset = indexOf(holder.freeSlots, slot);
        if (freeOffset >= 0 && freeOffset < holder.pageCapacity) {
            claimReward(player, holder.page * holder.pageCapacity + freeOffset, false, holder.page);
            return;
        }
        int premiumOffset = indexOf(holder.premiumSlots, slot);
        if (premiumOffset >= 0 && premiumOffset < holder.pageCapacity) {
            claimReward(player, holder.page * holder.pageCapacity + premiumOffset, true, holder.page);
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof MenuHolder) {
            event.setCancelled(true);
            if (event.getWhoClicked() instanceof Player player) {
                purgeMenuItems(player);
            }
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof MenuHolder
                && event.getPlayer() instanceof Player player) {
            purgeMenuItems(player);
        }
    }

    @EventHandler
    public void onMenuItemPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player
                && isMenuItem(event.getItem().getItemStack())) {
            event.setCancelled(true);
            event.getItem().remove();
            purgeMenuItems(player);
        }
    }

    @EventHandler
    public void onMenuItemDrop(PlayerDropItemEvent event) {
        if (isMenuItem(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
            purgeMenuItems(event.getPlayer());
        }
    }

    private void claimReward(Player player, int index, boolean premium, int page) {
        List<Map<?, ?>> levels = levels();
        if (index < 0 || index >= levels.size()) {
            return;
        }
        PlayerData data = plugin.getData(player);
        Map<?, ?> level = levels.get(index);
        int levelNumber = number(level, "level", index + 1);
        long requiredXp = number(level, "xp", 0);

        if (data.getTotalEarned() < requiredXp) {
            plugin.sendMessage(player, "reward.level-locked", Map.of(
                    "level", Integer.toString(levelNumber),
                    "xp", Long.toString(requiredXp)
            ));
            return;
        }
        if (premium && !hasPremiumRewardAccess(player)) {
            plugin.sendMessage(player, "reward.premium-locked", Map.of(
                    "level", Integer.toString(levelNumber)
            ));
            return;
        }
        if (data.getClaimed(premium).contains(levelNumber)) {
            plugin.sendMessage(player, "reward.already-claimed", Map.of(
                    "level", Integer.toString(levelNumber)
            ));
            return;
        }
        if (index == 0 && data.getBalance() < 3L) {
            plugin.sendMessage(player, "reward.first-requires-xp", Map.of(
                    "balance", Long.toString(data.getBalance()),
                    "required", "3"
            ));
            return;
        }

        Map<?, ?> reward = map(level.get(premium ? "premium" : "free"));
        if (!isValidReward(reward)) {
            plugin.sendMessage(player, "reward.invalid", Map.of(
                    "level", Integer.toString(levelNumber)
            ));
            plugin.getLogger().warning("Invalid " + (premium ? "premium" : "free")
                    + " reward configuration at level " + levelNumber + ".");
            return;
        }

        // Save the claim before delivery so a restart cannot duplicate this reward.
        data.getClaimed(premium).add(levelNumber);
        data.markDirty();
        plugin.saveData(data);
        giveReward(player, reward, levelNumber);
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.3f);

        String rewardName = string(reward, "name",
                string(reward, "material", "Особая награда"));
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("player", player.getName());
        placeholders.put("level", Integer.toString(levelNumber));
        placeholders.put("reward", rewardName);
        placeholders.put("amount", Integer.toString(number(reward, "amount", 1)));
        placeholders.put("track", premium ? "Премиум" : "Бесплатная");
        plugin.sendMessage(player, "reward.claimed", placeholders);
        openMain(player, page);
    }

    private boolean isValidReward(Map<?, ?> reward) {
        List<?> commands = list(reward.get("commands"));
        if (commands.stream().anyMatch(value -> value != null && !String.valueOf(value).isBlank())) {
            return true;
        }
        Material material = Material.matchMaterial(string(reward, "material", "PAPER"));
        int amount = number(reward, "amount", 1);
        return material != null && !material.isAir() && amount > 0;
    }

    private void giveReward(Player player, Map<?, ?> reward, int level) {
        List<?> commands = list(reward.get("commands"));
        if (!commands.isEmpty()) {
            for (Object rawCommand : commands) {
                String command = String.valueOf(rawCommand)
                        .replace("{player}", player.getName())
                        .replace("{level}", Integer.toString(level));
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
            }
            return;
        }

        Material material = Material.matchMaterial(string(reward, "material", "PAPER"));
        if (material == null || material.isAir()) {
            plugin.sendMessage(player, "reward.delivery-error");
            return;
        }
        int amount = Math.max(1, Math.min(1_000_000, number(reward, "amount", 1)));
        ItemStack stack = new ItemStack(material, amount);
        Map<Integer, ItemStack> overflow = player.getInventory().addItem(stack);
        overflow.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
    }

    private ItemStack rewardTrackItem(Player player, Map<?, ?> reward, int level, long requiredXp,
                                      boolean unlocked, boolean premium, boolean claimed,
                                      boolean firstReward, long balance) {
        Map<String, String> placeholders = Map.of(
                "level", Integer.toString(level),
                "xp", Long.toString(requiredXp),
                "track", premium ? "Премиум-награда" : "Бесплатная награда",
                "amount", Integer.toString(number(reward, "amount", 1)),
                "reward_name", string(reward, "name", "&fНаграда уровня " + level),
                "status", claimed ? "Уже получено" : !unlocked ? "Уровень закрыт" : "Нажмите, чтобы забрать",
                "balance", Long.toString(balance),
                "required_xp", "3"
        );

        boolean locked = premium && !hasPremiumRewardAccess(player);
        if (locked) {
            return configuredItem("items.locked-reward", Material.BARRIER,
                    "&c🔒 Премиум-награда уровня {level}",
                    List.of("&c🔒 Требуется право cwbp.premium"),
                    false, placeholders);
        }
        if (firstReward && balance < 3L) {
            return configuredItem("items.xp-locked-reward", Material.BARRIER,
                    "&c🔒 Недостаточно Боевого опыта",
                    List.of("&7Для первой награды нужно: &e{required_xp}",
                            "&7Твой баланс: &f{balance}"),
                    false, placeholders);
        }

        Material rewardMaterial = Material.matchMaterial(string(reward, "material", "CHEST"));
        if (rewardMaterial == null || rewardMaterial.isAir()) {
            rewardMaterial = Material.CHEST;
        }
        String title = string(reward, "name",
                menu().getString("items.reward.name", "&fНаграда уровня {level}"));
        List<String> lore;
        if (reward.containsKey("lore")) {
            lore = stringList(reward.get("lore"));
        } else {
            lore = menu().getStringList("items.reward.lore");
            if (lore.isEmpty()) {
                lore = List.of("{track}", "&7Требуется опыта: &b{xp}", "",
                        claimed ? "&a✔ Уже получено" : !unlocked ? "&c✖ Уровень ещё закрыт" : "&eНажмите, чтобы забрать");
            }
        }
        boolean glow = reward.containsKey("glow")
                ? Boolean.parseBoolean(String.valueOf(reward.get("glow")))
                : menu().getBoolean("items.reward.glow", claimed);
        return makeItem(rewardMaterial, replace(title, placeholders),
                replace(lore, placeholders), glow);
    }

    private ItemStack levelItem(int level, long requiredXp, boolean unlocked) {
        return configuredItem("items.level", unlocked ? Material.EXPERIENCE_BOTTLE : Material.BARRIER,
                (unlocked ? "&a" : "&7") + "Уровень {level}",
                List.of("&7Необходимо: &b{xp} Боевого опыта",
                        unlocked ? "&aУровень открыт" : "&cУровень закрыт"),
                unlocked, Map.of("level", Integer.toString(level),
                        "xp", Long.toString(requiredXp),
                        "status", unlocked ? "Открыт" : "Закрыт"));
    }

    private void setQuestRow(Inventory inventory, Player player, PlayerData data,
                             QuestCategory category, int[] questSlots) {
        List<QuestProgress> progressList = data.getQuests(category);
        for (int index = 0; index < questSlots.length; index++) {
            int slot = questSlots[index];
            if (slot < 0 || slot >= inventory.getSize()) {
                continue;
            }
            if (index >= progressList.size()) {
                setItem(inventory, slot,
                        configuredItem("items.empty-quest", Material.GRAY_STAINED_GLASS_PANE,
                                "&7Нет задания", List.of(), false, Map.of()));
                continue;
            }
            QuestProgress progress = progressList.get(index);
            QuestDefinition definition = plugin.getQuests().getDefinition(progress.getQuestId());
            if (definition == null) {
                setItem(inventory, slot,
                        configuredItem("items.unavailable-quest", Material.BARRIER,
                                "&cЗадание недоступно", List.of("&7ID: {id}"), false,
                                Map.of("id", progress.getQuestId())));
                continue;
            }

            boolean locked = category == QuestCategory.PREMIUM
                    && !plugin.getQuests().hasPremiumAccess(player);
            int goal = definition.amount();
            int current = Math.min(progress.getProgress(), goal);
            int percent = goal <= 0 ? 100 : current * 100 / goal;
            String state = locked ? "Заблокировано" : progress.isCompleted() ? "Выполнено" : "В процессе";
            Map<String, String> placeholders = Map.of(
                    "name", definition.name(),
                    "description", definition.description(),
                    "category", category.displayName(),
                    "reward", Integer.toString(plugin.getQuests().getQuestReward(category, index)),
                    "progress", Integer.toString(current),
                    "goal", Integer.toString(goal),
                    "percent", Integer.toString(percent),
                    "progress_bar", progressBar(current, goal),
                    "state", state,
                    "lock", locked ? "🔒 " : progress.isCompleted() ? "✔ " : ""
            );

            if (locked) {
                setItem(inventory, slot, configuredItem("items.locked-quest", Material.BARRIER,
                        "&c🔒 {name}", List.of("&c🔒 Требуется право cwbp.premium"),
                        false, placeholders));
            } else {
                Material icon = progress.isCompleted() ? Material.EMERALD : definition.icon();
                setItem(inventory, slot, configuredItem("items.quest", icon,
                        (progress.isCompleted() ? "&a✔ " : "&b") + "{name}",
                        List.of("&7Категория: &f{category}", "&7{description}", "",
                                "&eНаграда: &b+{reward} Боевого опыта",
                                "&a{progress_bar} &f{percent}% &7({progress}/{goal})", "",
                                progress.isCompleted() ? "&a✔ ВЫПОЛНЕНО" : "&eВыполняйте задание, чтобы получить награду."),
                        progress.isCompleted(), placeholders));
            }
        }
    }

    private void fillQuestEmptySlots(Inventory inventory) {
        String path = "quests.border.";
        Material first = material(menu().getString(path + "material", "LIGHT_BLUE_STAINED_GLASS_PANE"),
                Material.LIGHT_BLUE_STAINED_GLASS_PANE);
        String alternateName = menu().getString(path + "alternate-material", "LIME_STAINED_GLASS_PANE");
        Material second = alternateName == null || alternateName.isBlank()
                ? first : material(alternateName, first);
        String paneName = menu().getString(path + "name", " ");

        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (inventory.getItem(slot) != null) {
                continue;
            }
            Material selected = slot % 2 == 0 ? first : second;
            setItem(inventory, slot, makeItem(selected, paneName, List.of(), false));
        }
    }

    private String progressBar(int current, int goal) {
        int length = Math.max(1, Math.min(20, menu().getInt("progress-bar.length", 10)));
        int filled = goal <= 0 ? length
                : Math.max(0, Math.min(length, (int) Math.floor((double) current / goal * length)));
        String complete = menu().getString("progress-bar.complete", "■");
        String incomplete = menu().getString("progress-bar.incomplete", "□");
        String completeColor = menu().getString("progress-bar.complete-color", "&a");
        String incompleteColor = menu().getString("progress-bar.incomplete-color", "&7");
        return completeColor + complete.repeat(filled) + incompleteColor + incomplete.repeat(length - filled);
    }

    private String timer(PlayerData data, QuestCategory category) {
        long seconds = plugin.getQuests().getTimeLeftSeconds(data, category);
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        long remainingSeconds = seconds % 60;
        if (hours > 0) {
            return String.format("%dч %02dм", hours, minutes);
        }
        return String.format("%dм %02dс", minutes, remainingSeconds);
    }

    private int currentLevel(PlayerData data, List<Map<?, ?>> levels) {
        int current = 0;
        for (int index = 0; index < levels.size(); index++) {
            Map<?, ?> level = levels.get(index);
            if (data.getTotalEarned() >= number(level, "xp", 0)) {
                current = number(level, "level", index + 1);
            }
        }
        return current;
    }

    private List<Map<?, ?>> levels() {
        return new ArrayList<>(plugin.getConfig().getMapList("battlepass.levels"));
    }

    private boolean hasPremiumRewardAccess(Player player) {
        return player.hasPermission("cwbp.premium");
    }

    private void fillBorder(Inventory inventory, String section) {
        String path = section + ".border.";
        if (!menu().getBoolean(path + "enabled", true)) {
            return;
        }
        Material first = material(menu().getString(path + "material", "LIGHT_BLUE_STAINED_GLASS_PANE"),
                Material.LIGHT_BLUE_STAINED_GLASS_PANE);
        String alternateName = menu().getString(path + "alternate-material", "LIME_STAINED_GLASS_PANE");
        Material second = alternateName == null || alternateName.isBlank()
                ? first : material(alternateName, first);
        String paneName = menu().getString(path + "name", " ");
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            int row = slot / 9;
            int column = slot % 9;
            if (row == 0 || row == inventory.getSize() / 9 - 1 || column == 0 || column == 8) {
                Material selected = slot % 2 == 0 ? first : second;
                setItem(inventory, slot, makeItem(selected, paneName, List.of(), false));
            }
        }
    }

    private ItemStack configuredItem(String path, Material defaultMaterial, String defaultName,
                                     List<String> defaultLore, boolean defaultGlow,
                                     Map<String, String> placeholders) {
        Material selected = material(menu().getString(path + ".material",
                defaultMaterial.name()), defaultMaterial);
        String name = menu().getString(path + ".name", defaultName);
        List<String> lore = menu().contains(path + ".lore")
                ? menu().getStringList(path + ".lore") : defaultLore;
        boolean glow = menu().getBoolean(path + ".glow", defaultGlow);
        return makeItem(selected, replace(name, placeholders), replace(lore, placeholders), glow);
    }

    private ItemStack makeItem(Material material, String name, List<String> lore, boolean glow) {
        ItemStack stack = new ItemStack(material == null || material.isAir() ? Material.PAPER : material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(CWBattlePassPlugin.color(name));
            meta.setLore(lore.stream().map(CWBattlePassPlugin::color).toList());
            meta.addItemFlags(ItemFlag.values());
            meta.getPersistentDataContainer().set(menuItemKey, PersistentDataType.BYTE, (byte) 1);
            if (glow) {
                meta.addEnchant(Enchantment.UNBREAKING, 1, true);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private String replace(String input, Map<String, String> placeholders) {
        String result = input == null ? "" : input;
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            result = result.replace("{" + entry.getKey() + "}",
                    entry.getValue() == null ? "" : entry.getValue());
        }
        return result;
    }

    private List<String> replace(List<String> input, Map<String, String> placeholders) {
        return input.stream().map(line -> replace(line, placeholders)).toList();
    }

    private FileConfigurationView menu() {
        return new FileConfigurationView(plugin.getMenuConfig());
    }

    private int inventorySize(String path, int fallback) {
        int size = menu().getInt(path, fallback);
        size = Math.max(9, Math.min(54, size));
        return Math.max(9, (size / 9) * 9);
    }

    private int configuredSlot(String path, int fallback, int inventorySize) {
        int value = menu().getInt(path, fallback);
        if (value < 0) {
            return -1;
        }
        return value < inventorySize ? value : fallback >= 0 && fallback < inventorySize ? fallback : -1;
    }

    private void setConfigured(Inventory inventory, String slotPath, ItemStack item) {
        setItem(inventory, configuredSlot(slotPath, -1, inventory.getSize()), item);
    }

    private void setItem(Inventory inventory, int slot, ItemStack item) {
        if (slot >= 0 && slot < inventory.getSize() && item != null) {
            inventory.setItem(slot, item);
        }
    }

    private int[] slots(String path, int[] defaults) {
        List<Integer> configured = menu().getIntegerList(path);
        if (!menu().contains(path) || configured.isEmpty()) {
            return validSlots(defaults, inventorySize(path.startsWith("quests") ? "quests.size" : "main.size", 54));
        }
        int size = inventorySize(path.startsWith("quests") ? "quests.size" : "main.size", 54);
        return configured.stream().filter(slot -> slot >= 0 && slot < size)
                .mapToInt(Integer::intValue).toArray();
    }

    private int[] validSlots(int[] values, int size) {
        return java.util.Arrays.stream(values).filter(slot -> slot >= 0 && slot < size).toArray();
    }

    private int slotAt(int[] values, int index) {
        return index >= 0 && index < values.length ? values[index] : -1;
    }

    private int indexOf(int[] values, int slot) {
        for (int index = 0; index < values.length; index++) {
            if (values[index] == slot) {
                return index;
            }
        }
        return -1;
    }

    private Material material(String name, Material fallback) {
        Material value = name == null ? null : Material.matchMaterial(name);
        return value == null || value.isAir() ? fallback : value;
    }

    private Map<?, ?> map(Object value) {
        return value instanceof Map<?, ?> result ? result : Map.of();
    }

    private List<?> list(Object value) {
        return value instanceof List<?> result ? result : List.of();
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> values)) {
            return List.of();
        }
        return values.stream().map(String::valueOf).toList();
    }

    private String string(Map<?, ?> map, String key, String fallback) {
        Object value = map.get(key);
        return value == null ? fallback : String.valueOf(value);
    }

    private int number(Map<?, ?> map, String key, int fallback) {
        Object value = map.get(key);
        return value instanceof Number number ? number.intValue() : fallback;
    }

    // Small wrapper keeps all GUI-related configuration in menu.yml.
    private record FileConfigurationView(org.bukkit.configuration.file.FileConfiguration source) {
        String getString(String path, String fallback) {
            return source.getString("menu." + path, fallback);
        }
        List<String> getStringList(String path) {
            return source.getStringList("menu." + path);
        }
        List<Integer> getIntegerList(String path) {
            return source.getIntegerList("menu." + path);
        }
        boolean getBoolean(String path, boolean fallback) {
            return source.getBoolean("menu." + path, fallback);
        }
        int getInt(String path, int fallback) {
            return source.getInt("menu." + path, fallback);
        }
        boolean contains(String path) {
            return source.contains("menu." + path);
        }
    }

    private static final class MenuHolder implements InventoryHolder {
        private final MenuType type;
        private final int page;
        private final int pageCapacity;
        private final int[] freeSlots;
        private final int[] levelSlots;
        private final int[] premiumSlots;
        private Inventory inventory;

        private MenuHolder(MenuType type, int page, int pageCapacity,
                           int[] freeSlots, int[] levelSlots, int[] premiumSlots) {
            this.type = type;
            this.page = page;
            this.pageCapacity = pageCapacity;
            this.freeSlots = freeSlots;
            this.levelSlots = levelSlots;
            this.premiumSlots = premiumSlots;
        }

        private void setInventory(Inventory inventory) {
            this.inventory = inventory;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}