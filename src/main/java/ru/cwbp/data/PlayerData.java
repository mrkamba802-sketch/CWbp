package ru.cwbp.data;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class PlayerData {
    public enum QuestCategory {
        STANDARD("standard", "Обычные"),
        MEDIUM("medium", "Средние"),
        PREMIUM("premium", "Премиум");

        private final String key;
        private final String displayName;

        QuestCategory(String key, String displayName) {
            this.key = key;
            this.displayName = displayName;
        }

        public String key() {
            return key;
        }

        public String displayName() {
            return displayName;
        }

        public static QuestCategory fromKey(String key) {
            for (QuestCategory category : values()) {
                if (category.key.equalsIgnoreCase(key)) {
                    return category;
                }
            }
            return null;
        }
    }

    public static final class QuestProgress {
        private final String questId;
        private int progress;
        private boolean completed;

        public QuestProgress(String questId, int progress, boolean completed) {
            this.questId = questId;
            this.progress = Math.max(0, progress);
            this.completed = completed;
        }

        public String getQuestId() {
            return questId;
        }

        public int getProgress() {
            return progress;
        }

        public void setProgress(int progress) {
            this.progress = Math.max(0, progress);
        }

        public boolean isCompleted() {
            return completed;
        }

        public void setCompleted(boolean completed) {
            this.completed = completed;
        }
    }

    private final UUID uuid;
    private String name;
    private volatile long balance;
    private long totalEarned;
    private final Set<Integer> freeClaimed = new HashSet<>();
    private final Set<Integer> premiumClaimed = new HashSet<>();
    private final EnumMap<QuestCategory, List<QuestProgress>> quests =
            new EnumMap<>(QuestCategory.class);
    private final EnumMap<QuestCategory, Long> resetAt =
            new EnumMap<>(QuestCategory.class);
    private boolean dirty = true;

    public PlayerData(UUID uuid, String name) {
        this.uuid = uuid;
        this.name = name == null ? "Unknown" : name;
        for (QuestCategory category : QuestCategory.values()) {
            quests.put(category, new ArrayList<>());
            resetAt.put(category, 0L);
        }
    }

    public UUID getUuid() {
        return uuid;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        if (name != null && !name.isBlank()) {
            this.name = name;
            dirty = true;
        }
    }

    public long getBalance() {
        return balance;
    }

    public void setBalance(long balance) {
        this.balance = Math.max(0L, balance);
        dirty = true;
    }

    public long getTotalEarned() {
        return totalEarned;
    }

    public void setTotalEarned(long totalEarned) {
        this.totalEarned = Math.max(0L, totalEarned);
        dirty = true;
    }

    public Set<Integer> getClaimed(boolean premium) {
        return premium ? premiumClaimed : freeClaimed;
    }

    public List<QuestProgress> getQuests(QuestCategory category) {
        return quests.get(category);
    }

    public long getResetAt(QuestCategory category) {
        return resetAt.getOrDefault(category, 0L);
    }

    public void setResetAt(QuestCategory category, long timestamp) {
        resetAt.put(category, Math.max(0L, timestamp));
        dirty = true;
    }

    public void markDirty() {
        dirty = true;
    }

    public boolean isDirty() {
        return dirty;
    }

    public void clearDirty() {
        dirty = false;
    }

    public void resetSeason() {
        balance = 0L;
        totalEarned = 0L;
        freeClaimed.clear();
        premiumClaimed.clear();
        for (QuestCategory category : QuestCategory.values()) {
            quests.get(category).clear();
            resetAt.put(category, 0L);
        }
        dirty = true;
    }
}
