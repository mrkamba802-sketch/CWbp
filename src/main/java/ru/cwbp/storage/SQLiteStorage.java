package ru.cwbp.storage;

import ru.cwbp.data.PlayerData;
import ru.cwbp.data.PlayerData.QuestCategory;
import ru.cwbp.data.PlayerData.QuestProgress;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

public final class SQLiteStorage {
    private final Path databasePath;
    private Connection connection;

    public SQLiteStorage(Path dataFolder) {
        this.databasePath = dataFolder.resolve("database.db");
    }

    public synchronized void open() throws SQLException, IOException {
        Files.createDirectories(databasePath.getParent());
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException exception) {
            throw new IllegalStateException("SQLite JDBC driver was not packaged into the plugin.", exception);
        }

        connection = DriverManager.getConnection("jdbc:sqlite:" + databasePath);
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA journal_mode=WAL");
            statement.execute("PRAGMA synchronous=NORMAL");
            statement.execute("PRAGMA busy_timeout=5000");
            statement.execute("""
                    CREATE TABLE IF NOT EXISTS players (
                        uuid TEXT PRIMARY KEY,
                        name TEXT NOT NULL,
                        balance INTEGER NOT NULL DEFAULT 0,
                        total_earned INTEGER NOT NULL DEFAULT 0,
                        free_claimed TEXT NOT NULL DEFAULT '',
                        premium_claimed TEXT NOT NULL DEFAULT '',
                        standard_reset INTEGER NOT NULL DEFAULT 0,
                        medium_reset INTEGER NOT NULL DEFAULT 0,
                        premium_reset INTEGER NOT NULL DEFAULT 0,
                        quests TEXT NOT NULL DEFAULT ''
                    )
                    """);
            statement.execute("CREATE INDEX IF NOT EXISTS idx_players_name ON players(name COLLATE NOCASE)");
        }
    }

    public synchronized PlayerData load(UUID uuid, String fallbackName) {
        PlayerData data = new PlayerData(uuid, fallbackName);
        String sql = "SELECT * FROM players WHERE uuid = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, uuid.toString());
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return data;
                }
                data.setName(result.getString("name"));
                data.setBalance(result.getLong("balance"));
                data.setTotalEarned(result.getLong("total_earned"));
                parseClaimed(result.getString("free_claimed"), data.getClaimed(false));
                parseClaimed(result.getString("premium_claimed"), data.getClaimed(true));
                data.setResetAt(QuestCategory.STANDARD, result.getLong("standard_reset"));
                data.setResetAt(QuestCategory.MEDIUM, result.getLong("medium_reset"));
                data.setResetAt(QuestCategory.PREMIUM, result.getLong("premium_reset"));
                parseQuests(result.getString("quests"), data);
                data.clearDirty();
                return data;
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not load BattlePass data for " + uuid, exception);
        }
    }

    public synchronized void save(PlayerData data) {
        String sql = """
                INSERT INTO players (
                    uuid, name, balance, total_earned, free_claimed, premium_claimed,
                    standard_reset, medium_reset, premium_reset, quests
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(uuid) DO UPDATE SET
                    name = excluded.name,
                    balance = excluded.balance,
                    total_earned = excluded.total_earned,
                    free_claimed = excluded.free_claimed,
                    premium_claimed = excluded.premium_claimed,
                    standard_reset = excluded.standard_reset,
                    medium_reset = excluded.medium_reset,
                    premium_reset = excluded.premium_reset,
                    quests = excluded.quests
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, data.getUuid().toString());
            statement.setString(2, data.getName());
            statement.setLong(3, data.getBalance());
            statement.setLong(4, data.getTotalEarned());
            statement.setString(5, serializeClaimed(data.getClaimed(false)));
            statement.setString(6, serializeClaimed(data.getClaimed(true)));
            statement.setLong(7, data.getResetAt(QuestCategory.STANDARD));
            statement.setLong(8, data.getResetAt(QuestCategory.MEDIUM));
            statement.setLong(9, data.getResetAt(QuestCategory.PREMIUM));
            statement.setString(10, serializeQuests(data));
            statement.executeUpdate();
            data.clearDirty();
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not save BattlePass data for " + data.getUuid(), exception);
        }
    }

    public synchronized Optional<UUID> findUuidByName(String name) {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT uuid FROM players WHERE name = ? COLLATE NOCASE LIMIT 1")) {
            statement.setString(1, name);
            try (ResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    return Optional.of(UUID.fromString(result.getString(1)));
                }
            }
            return Optional.empty();
        } catch (SQLException | IllegalArgumentException exception) {
            throw new IllegalStateException("Could not find player " + name, exception);
        }
    }

    public synchronized long getBalance(UUID uuid) {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT balance FROM players WHERE uuid = ?")) {
            statement.setString(1, uuid.toString());
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Math.max(0L, result.getLong(1)) : 0L;
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not read balance for " + uuid, exception);
        }
    }

    public synchronized void wipe() {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("DELETE FROM players");
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not wipe BattlePass database", exception);
        }
    }

    public synchronized void close() {
        if (connection == null) {
            return;
        }
        try {
            connection.close();
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not close BattlePass database", exception);
        } finally {
            connection = null;
        }
    }

    private String serializeQuests(PlayerData data) {
        StringBuilder builder = new StringBuilder();
        for (QuestCategory category : QuestCategory.values()) {
            for (QuestProgress progress : data.getQuests(category)) {
                if (!builder.isEmpty()) {
                    builder.append('\n');
                }
                builder.append(category.key()).append(';')
                        .append(progress.getQuestId()).append(';')
                        .append(progress.getProgress()).append(';')
                        .append(progress.isCompleted());
            }
        }
        return builder.toString();
    }

    private void parseQuests(String serialized, PlayerData data) {
        if (serialized == null || serialized.isBlank()) {
            return;
        }
        for (String line : serialized.split("\\n")) {
            String[] parts = line.split(";", -1);
            if (parts.length != 4) {
                continue;
            }
            QuestCategory category = QuestCategory.fromKey(parts[0]);
            if (category == null) {
                continue;
            }
            try {
                data.getQuests(category).add(new QuestProgress(
                        parts[1], Integer.parseInt(parts[2]), Boolean.parseBoolean(parts[3])));
            } catch (NumberFormatException ignored) {
                // Ignore a malformed row instead of preventing the player from joining.
            }
        }
    }

    private String serializeClaimed(Set<Integer> claimed) {
        return claimed.stream().sorted().map(String::valueOf).collect(Collectors.joining(","));
    }

    private void parseClaimed(String serialized, Set<Integer> destination) {
        if (serialized == null || serialized.isBlank()) {
            return;
        }
        for (String part : serialized.split(",")) {
            try {
                destination.add(Integer.parseInt(part));
            } catch (NumberFormatException ignored) {
                // Ignore invalid reward IDs.
            }
        }
    }
}
