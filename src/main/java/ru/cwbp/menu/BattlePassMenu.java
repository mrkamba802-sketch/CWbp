package ru.cwbp.menu;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import ru.cwbp.CWBattlePassPlugin;
import ru.cwbp.data.PlayerData;
import ru.cwbp.data.PlayerData.QuestCategory;
import ru.cwbp.data.PlayerData.QuestProgress;
import ru.cwbp.quest.QuestService;
import ru.cwbp.quest.QuestService.QuestDefinition;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class BattlePassMenu implements Listener {
    private enum MenuType {
        MAIN, QUESTS
    }

    private static final int[] STANDARD_SLOTS = {10, 12, 14, 16};
    private static final int[] MEDIUM_SLOTS = {20, 22, 24};
    private static final int[] PREMIUM_SLOTS = {28, 30, 32, 34};

    private final CWBattlePassPlugin plugin;

    public BattlePassMenu(CWBattlePassPlugin plugin) {
        this.plugin = plugin;
    }

    public void openMain(Player player, int requestedPage) {
        List<Map<?, ?>> levels = levels();
        int maxPage = Math.max(0, (levels.size() - 1) / 7);
        int page = Math.max(0, Math.min(requestedPage, maxPage));
        MenuHolder holder = new MenuHolder(MenuType.MAIN, page);
        Inventory inventory = Bukkit.createInventory(holder, 54,
                CWBattlePassPlugin.color("&8✦ &bБоевой пропуск &8| &fСтраница " + (page + 1)));
        holder.setInventory(inventory);
        fillBorder(inventory);

        PlayerData data = plugin.getData(player);
        for (int offset = 0; offset < 7; offset++) {
            int index = page * 7 + offset;
            if (index >= levels.size()) {
                ItemStack empty = item(Material.GRAY_STAINED_GLASS_PANE, "&7—", List.of(), false);
                inventory.setItem(10 + offset, empty);
                inventory.setItem(19 + offset, empty);
                inventory.setItem(28 + offset, empty);
                continue;
            }

            Map<?, ?> level = levels.get(index);
            int levelNumber = number(level, "level", index + 1);
            long requiredXp = number(level, "xp", 0);
            boolean unlocked = data.getTotalEarned() >= requiredXp;

            Map<?, ?> freeReward = map(level.get("free"));
            Map<?, ?> premiumReward = map(level.get("premium"));
            inventory.setItem(10 + offset,
                    rewardTrackItem(player, freeReward, levelNumber, requiredXp, unlocked, false,
                            data.getClaimed(false).contains(levelNumber)));
            inventory.setItem(19 + offset, levelItem(levelNumber, requiredXp, unlocked));
            inventory.setItem(28 + offset,
                    rewardTrackItem(player, premiumReward, levelNumber, requiredXp, unlocked, true,
                            data.getClaimed(true).contains(levelNumber)));
        }

        inventory.setItem(4, item(Material.NETHER_STAR, "&b✦ &fБОЕВОЙ ПРОПУСК",
                List.of("&7Текущий уровень: &b" + currentLevel(data, levels),
                        "&7Накоплено: &b" + data.getTotalEarned() + " &7Боевого опыта",
                        "&7Баланс: &e" + data.getBalance(),
                        "",
                        "&aНажмите на награду, чтобы забрать её."), true));
        inventory.setItem(45, item(Material.ARROW, "&e← Назад",
                List.of("&7Предыдущая страница"), false));
        inventory.setItem(49, item(Material.SUNFLOWER, "&eВаш баланс",
                List.of("&7Боевой опыт: &b" + data.getBalance(),
                        "&7Всего заработано за сезон: &f" + data.getTotalEarned()), true));
        inventory.setItem(51, item(Material.BOOK, "&bЗадания Боевого Пропуска",
                List.of("&7Открыть все 3 категории заданий",
                        "&7на одной странице."), true));
        inventory.setItem(53, item(Material.ARROW, "&eВперёд →",
                List.of("&7Следующая страница"), false));

        player.openInventory(inventory);
    }

    public void openQuests(Player player) {
        PlayerData data = plugin.getData(player);
        plugin.getQuests().ensureQuests(player, data);
        plugin.saveData(data);

        MenuHolder holder = new MenuHolder(MenuType.QUESTS, 0);
        Inventory inventory = Bukkit.createInventory(holder, 54,
                CWBattlePassPlugin.color("&8✦ &bВсе задания Боевого Пропуска"));
        holder.setInventory(inventory);
        fillBorder(inventory);

        inventory.setItem(4, item(Material.ENCHANTED_BOOK, "&b✦ &fВАШИ ЗАДАНИЯ",
                List.of("&7Баланс: &e" + data.getBalance() + " Боевого опыта",
                        "&7Всего заработано: &b" + data.getTotalEarned(),
                        "",
                        "&fОбычные: &e" + timer(data, QuestCategory.STANDARD),
                        "&fСредние: &e" + timer(data, QuestCategory.MEDIUM),
                        "&fПремиум: &e" + timer(data, QuestCategory.PREMIUM)), true));

        inventory.setItem(13, item(Material.LIGHT_BLUE_STAINED_GLASS_PANE, "&bОБЫЧНЫЕ ЗАДАНИЯ",
                List.of("&7Обновление каждые 4 часа"), false));
        inventory.setItem(21, item(Material.LIME_STAINED_GLASS_PANE, "&aСРЕДНИЕ ЗАДАНИЯ",
                List.of("&7Обновление каждые 24 часа"), false));
        inventory.setItem(31, item(Material.PURPLE_STAINED_GLASS_PANE, "&dПРЕМИУМ ЗАДАНИЯ",
                List.of("&7Доступ по праву cwbp.premium"), false));

        setQuestRow(inventory, player, data, QuestCategory.STANDARD, STANDARD_SLOTS);
        setQuestRow(inventory, player, data, QuestCategory.MEDIUM, MEDIUM_SLOTS);
        setQuestRow(inventory, player, data, QuestCategory.PREMIUM, PREMIUM_SLOTS);

        inventory.setItem(40, item(Material.CLOCK, "&bОбычные задания",
                List.of("&7Обновление через: &f" + timer(data, QuestCategory.STANDARD)), false));
        inventory.setItem(41, item(Material.CLOCK, "&bСредние задания",
                List.of("&7Обновление через: &f" + timer(data, QuestCategory.MEDIUM)), false));
        inventory.setItem(42, item(Material.CLOCK, "&bПремиум задания",
                List.of("&7Обновление через: &f" + timer(data, QuestCategory.PREMIUM)), false));
        inventory.setItem(49, item(Material.ARROW, "&e← Вернуться к пропуску",
                List.of("&7Вернуться к наградам"), false));

        player.openInventory(inventory);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof MenuHolder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)
                || event.getClickedInventory() != event.getView().getTopInventory()) {
            return;
        }

        int slot = event.getRawSlot();
        if (holder.type == MenuType.QUESTS) {
            if (slot == 49) {
                openMain(player, 0);
            }
            return;
        }

        if (slot == 45) {
            openMain(player, holder.page - 1);
        } else if (slot == 53) {
            openMain(player, holder.page + 1);
        } else if (slot == 51) {
            openQuests(player);
        } else if (slot >= 10 && slot <= 16) {
            claimReward(player, holder.page * 7 + slot - 10, false, holder.page);
        } else if (slot >= 28 && slot <= 34) {
            claimReward(player, holder.page * 7 + slot - 28, true, holder.page);
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof MenuHolder) {
            event.setCancelled(true);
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
            player.sendMessage(CWBattlePassPlugin.color("&cЭтот уровень ещё не открыт."));
            return;
        }
        if (premium && !hasPremiumRewardAccess(player)) {
            player.sendMessage(CWBattlePassPlugin.color("&cДля премиум-наград требуется право anarchybp.premium."));
            return;
        }
        if (data.getClaimed(premium).contains(levelNumber)) {
            player.sendMessage(CWBattlePassPlugin.color("&eЭта награда уже получена."));
            return;
        }

        Map<?, ?> reward = map(level.get(premium ? "premium" : "free"));
        if (!isValidReward(reward)) {
            player.sendMessage(CWBattlePassPlugin.color("&cНаграда настроена некорректно. Сообщите администрации."));
            plugin.getLogger().warning("Invalid " + (premium ? "premium" : "free")
                    + " reward configuration at level " + levelNumber + ".");
            return;
        }

        // Persist the claim before delivery: a server crash cannot let the same reward be claimed twice.
        data.getClaimed(premium).add(levelNumber);
        data.markDirty();
        plugin.saveData(data);
        giveReward(player, reward, levelNumber);
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.3f);
        player.sendMessage(CWBattlePassPlugin.color("&aНаграда уровня &f" + levelNumber + " &aполучена!"));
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
            player.sendMessage(CWBattlePassPlugin.color("&cУ награды не настроен предмет или команда."));
            return;
        }
        int amount = Math.max(1, Math.min(1_000_000, number(reward, "amount", 1)));
        ItemStack stack = new ItemStack(material, amount);
        Map<Integer, ItemStack> overflow = player.getInventory().addItem(stack);
        overflow.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
    }

    private ItemStack rewardTrackItem(Player player, Map<?, ?> reward, int level, long requiredXp,
                                      boolean unlocked, boolean premium, boolean claimed) {
        boolean locked = premium && !hasPremiumRewardAccess(player);
        Material material = Material.matchMaterial(string(reward, "material", "CHEST"));
        if (material == null) {
            material = Material.CHEST;
        }
        if (locked) {
            material = Material.BARRIER;
        }
        String title = locked ? "&c🔒 Премиум-награда уровня " + level
                : string(reward, "name", "&fНаграда уровня " + level);
        List<String> lore = new ArrayList<>();
        lore.add(premium ? "&dПремиум-награда" : "&aБесплатная награда");
        lore.add("&7Требуется опыта: &b" + requiredXp);
        lore.add("");
        if (claimed) {
            lore.add("&a✔ Уже получено");
        } else if (locked) {
            lore.add("&c🔒 Требуется право anarchybp.premium");
        } else if (!unlocked) {
            lore.add("&c✖ Уровень ещё закрыт");
        } else {
            lore.add("&eНажмите, чтобы забрать");
        }
        return item(material, title, lore, claimed);
    }

    private ItemStack levelItem(int level, long requiredXp, boolean unlocked) {
        return item(unlocked ? Material.EXPERIENCE_BOTTLE : Material.GRAY_DYE,
                (unlocked ? "&a" : "&7") + "Уровень " + level,
                List.of("&7Необходимо: &b" + requiredXp + " Боевого опыта",
                        unlocked ? "&aУровень открыт" : "&cУровень закрыт"), unlocked);
    }

    private void setQuestRow(Inventory inventory, Player player, PlayerData data,
                             QuestCategory category, int[] slots) {
        List<QuestProgress> progressList = data.getQuests(category);
        for (int index = 0; index < slots.length; index++) {
            if (index >= progressList.size()) {
                inventory.setItem(slots[index],
                        item(Material.GRAY_STAINED_GLASS_PANE, "&7Нет задания", List.of(), false));
                continue;
            }
            QuestProgress progress = progressList.get(index);
            QuestDefinition definition = plugin.getQuests().getDefinition(progress.getQuestId());
            if (definition == null) {
                inventory.setItem(slots[index],
                        item(Material.BARRIER, "&cЗадание недоступно",
                                List.of("&7ID: " + progress.getQuestId()), false));
                continue;
            }

            boolean locked = category == QuestCategory.PREMIUM
                    && !plugin.getQuests().hasPremiumAccess(player);
            Material icon = locked ? Material.BARRIER
                    : progress.isCompleted() ? Material.EMERALD : definition.icon();
            int goal = definition.amount();
            int current = Math.min(progress.getProgress(), goal);
            int percent = goal <= 0 ? 100 : current * 100 / goal;
            List<String> lore = new ArrayList<>();
            lore.add("&7Категория: &f" + category.displayName());
            lore.add("&7" + definition.description());
            lore.add("");
            lore.add("&eНаграда: &b+" + definition.reward() + " Боевого опыта");
            lore.add("&a" + progressBar(current, goal) + " &f" + percent + "% &7(" + current + "/" + goal + ")");
            if (locked) {
                lore.add("");
                lore.add("&c🔒 Требуется право cwbp.premium");
            } else if (progress.isCompleted()) {
                lore.add("");
                lore.add("&a✔ ВЫПОЛНЕНО");
            } else {
                lore.add("");
                lore.add("&eВыполняйте задание, чтобы получить награду.");
            }

            ItemStack questItem = item(icon,
                    (progress.isCompleted() ? "&a✔ " : locked ? "&c🔒 " : "&b") + definition.name(),
                    lore, progress.isCompleted());
            inventory.setItem(slots[index], questItem);
        }
    }

    private String progressBar(int current, int goal) {
        int filled = goal <= 0 ? 10 : Math.max(0, Math.min(10, (int) Math.floor((double) current / goal * 10)));
        return "&a" + "■".repeat(filled) + "&7" + "□".repeat(10 - filled);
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
        return player.hasPermission("anarchybp.premium");
    }

    private void fillBorder(Inventory inventory) {
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            int row = slot / 9;
            int column = slot % 9;
            if (row == 0 || row == 5 || column == 0 || column == 8) {
                Material material = (slot % 2 == 0)
                        ? Material.LIGHT_BLUE_STAINED_GLASS_PANE
                        : Material.LIME_STAINED_GLASS_PANE;
                inventory.setItem(slot, item(material, " ", List.of(), false));
            }
        }
    }

    private ItemStack item(Material material, String name, List<String> lore, boolean glow) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(CWBattlePassPlugin.color(name));
            meta.setLore(lore.stream().map(CWBattlePassPlugin::color).toList());
            meta.addItemFlags(ItemFlag.values());
            if (glow) {
                meta.addEnchant(Enchantment.UNBREAKING, 1, true);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private Map<?, ?> map(Object value) {
        return value instanceof Map<?, ?> result ? result : Map.of();
    }

    private List<?> list(Object value) {
        return value instanceof List<?> result ? result : List.of();
    }

    private String string(Map<?, ?> map, String key, String fallback) {
        Object value = map.get(key);
        return value == null ? fallback : String.valueOf(value);
    }

    private int number(Map<?, ?> map, String key, int fallback) {
        Object value = map.get(key);
        return value instanceof Number number ? number.intValue() : fallback;
    }

    private static final class MenuHolder implements InventoryHolder {
        private final MenuType type;
        private final int page;
        private Inventory inventory;

        private MenuHolder(MenuType type, int page) {
            this.type = type;
            this.page = page;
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
