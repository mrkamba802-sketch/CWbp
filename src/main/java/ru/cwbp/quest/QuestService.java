package ru.cwbp.quest;

import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import ru.cwbp.CWBattlePassPlugin;
import ru.cwbp.data.PlayerData;
import ru.cwbp.data.PlayerData.QuestCategory;
import ru.cwbp.data.PlayerData.QuestProgress;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

public final class QuestService {
    public enum QuestType {
        KILL_PLAYER, KILL_MOB, MINE_BLOCK, CRAFT_ITEM, FISH, PLAY_TIME
    }

    public record QuestDefinition(
            String id,
            String name,
            String description,
            QuestType type,
            String target,
            int amount,
            int reward,
            Material icon
    ) {}

    private final CWBattlePassPlugin plugin;
    private final EnumMap<QuestCategory, List<QuestDefinition>> pools =
            new EnumMap<>(QuestCategory.class);
    private final Map<String, QuestDefinition> definitions = new HashMap<>();

    public QuestService(CWBattlePassPlugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public void reload() {
        pools.clear();
        definitions.clear();
        for (QuestCategory category : QuestCategory.values()) {
            List<QuestDefinition> pool = new ArrayList<>();
            String path = "quests.pools." + category.key();
            for (Map<?, ?> raw : plugin.getConfig().getMapList(path)) {
                String id = string(raw, "id", "");
                String typeName = string(raw, "type", "");
                if (!id.matches("[A-Za-z0-9_-]{1,64}")) {
                    plugin.getLogger().warning("Quest with invalid id in " + path + " was skipped.");
                    continue;
                }
                QuestType type;
                try {
                    type = QuestType.valueOf(typeName.toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException exception) {
                    plugin.getLogger().warning("Unknown quest type '" + typeName + "' for " + id);
                    continue;
                }
                String materialName = string(raw, "icon", "PAPER");
                Material icon = Material.matchMaterial(materialName);
                if (icon == null) {
                    icon = Material.PAPER;
                }
                QuestDefinition definition = new QuestDefinition(
                        id,
                        string(raw, "name", id),
                        string(raw, "description", ""),
                        type,
                        string(raw, "target", "ANY").toUpperCase(Locale.ROOT),
                        Math.max(1, Math.min(1_000_000, integer(raw, "amount", 1))),
                        Math.max(0, Math.min(1_000_000, integer(raw, "reward", 1))),
                        icon
                );
                if (definitions.putIfAbsent(id, definition) != null) {
                    plugin.getLogger().warning("Duplicate quest id '" + id + "' was skipped.");
                    continue;
                }
                pool.add(definition);
            }
            pools.put(category, pool);
        }
    }

    public void ensureQuests(Player player, PlayerData data) {
        long now = System.currentTimeMillis() / 1000L;
        for (QuestCategory category : QuestCategory.values()) {
            int required = requiredCount(category);
            List<QuestProgress> active = data.getQuests(category);
            if (data.getResetAt(category) <= now || active.size() != required) {
                active.clear();
                List<QuestDefinition> pool = new ArrayList<>(pools.getOrDefault(category, List.of()));
                Collections.shuffle(pool, ThreadLocalRandom.current());
                int count = Math.min(required, pool.size());
                for (int index = 0; index < count; index++) {
                    active.add(new QuestProgress(pool.get(index).id(), 0, false));
                }
                data.setResetAt(category, now + resetDurationSeconds(category));
                data.markDirty();
                if (count < required) {
                    plugin.getLogger().warning("Quest pool " + category.key() + " has " + pool.size()
                            + " entries; configured count is " + required + ".");
                }
            }
        }
    }

    public void progress(Player player, QuestType type, String target, int amount) {
        if (amount <= 0) {
            return;
        }
        PlayerData data = plugin.getData(player);
        ensureQuests(player, data);
        for (QuestCategory category : QuestCategory.values()) {
            if (category == QuestCategory.PREMIUM && !player.hasPermission("cwbp.premium")) {
                continue;
            }
            List<QuestProgress> active = data.getQuests(category);
            for (int index = 0; index < active.size(); index++) {
                QuestProgress progress = active.get(index);
                if (progress.isCompleted()) {
                    continue;
                }
                QuestDefinition definition = definitions.get(progress.getQuestId());
                if (definition == null || definition.type() != type
                        || !targetMatches(definition.target(), target, type)) {
                    continue;
                }

                int newProgress = (int) Math.min((long) definition.amount(),
                        (long) progress.getProgress() + amount);
                progress.setProgress(newProgress);
                data.markDirty();
                if (newProgress >= definition.amount()) {
                    progress.setCompleted(true);
                    int reward = getQuestReward(category, index);
                    plugin.addBattleXp(data, reward);
                    player.sendMessage(CWBattlePassPlugin.color("&a✔ Задание выполнено: &f"
                            + definition.name() + " &7(+" + reward + " Боевого опыта)"));
                    player.playSound(player.getLocation(),
                            org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.25f);
                }
            }
        }
    }

    public int getQuestReward(QuestCategory category, int index) {
        int[] defaults = switch (category) {
            case STANDARD -> new int[]{1, 2, 2, 1};
            case MEDIUM -> new int[]{3, 2, 3};
            case PREMIUM -> new int[]{3, 4, 4, 3};
        };
        List<Integer> configured = plugin.getConfig().getIntegerList("quests.rewards." + category.key());
        int reward = index >= 0 && index < configured.size()
                ? configured.get(index)
                : index >= 0 && index < defaults.length ? defaults[index] : 0;
        return Math.max(0, Math.min(1_000_000, reward));
    }

    public QuestDefinition getDefinition(String id) {
        return definitions.get(id);
    }

    public long getTimeLeftSeconds(PlayerData data, QuestCategory category) {
        long now = System.currentTimeMillis() / 1000L;
        return Math.max(0L, data.getResetAt(category) - now);
    }

    public boolean hasPremiumAccess(Player player) {
        return player.hasPermission("cwbp.premium");
    }

    private boolean targetMatches(String required, String actual, QuestType type) {
        String target = actual == null ? "ANY" : actual.toUpperCase(Locale.ROOT);
        if (required.equals("ANY") || required.equals(target)) {
            return true;
        }
        if (required.equals("ANY_ORE")) {
            return target.endsWith("_ORE");
        }
        if (required.equals("ANY_BLOCK")) {
            Material material = Material.matchMaterial(target);
            return material != null && material.isBlock();
        }
        if (required.equals("ANY_FISH")) {
            Material material = Material.matchMaterial(target);
            return material == Material.COD || material == Material.SALMON
                    || material == Material.TROPICAL_FISH || material == Material.PUFFERFISH;
        }
        return false;
    }

    private long resetDurationSeconds(QuestCategory category) {
        FileConfiguration config = plugin.getConfig();
        return switch (category) {
            case STANDARD -> Math.min(8760L, Math.max(1L, config.getLong("quests.reset-hours.standard", 4L))) * 3600L;
            case MEDIUM -> Math.min(8760L, Math.max(1L, config.getLong("quests.reset-hours.medium", 24L))) * 3600L;
            case PREMIUM -> Math.min(8760L,
                    Math.max(1L, config.getLong("quests.reset-hours.premium", 168L))) * 3600L;
        };
    }

    private int requiredCount(QuestCategory category) {
        int maximum = switch (category) {
            case STANDARD -> 4;
            case MEDIUM -> 3;
            case PREMIUM -> 4;
        };
        return Math.max(0, Math.min(maximum,
                plugin.getConfig().getInt("quests.active-count." + category.key(), maximum)));
    }

    private String string(Map<?, ?> map, String key, String fallback) {
        Object value = map.get(key);
        return value == null ? fallback : String.valueOf(value);
    }

    private int integer(Map<?, ?> map, String key, int fallback) {
        Object value = map.get(key);
        return value instanceof Number number ? number.intValue() : fallback;
    }
}
