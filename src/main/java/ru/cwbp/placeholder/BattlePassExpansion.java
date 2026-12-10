package ru.cwbp.placeholder;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;
import ru.cwbp.CWBattlePassPlugin;

public final class BattlePassExpansion extends PlaceholderExpansion {
    private final CWBattlePassPlugin plugin;

    public BattlePassExpansion(CWBattlePassPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "battle_pass";
    }

    @Override
    public @NotNull String getAuthor() {
        return "CW-BattlePass";
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
        if (player == null || !params.isEmpty()) {
            return null;
        }
        return Long.toString(plugin.getBattleXp(player.getUniqueId()));
    }
}
