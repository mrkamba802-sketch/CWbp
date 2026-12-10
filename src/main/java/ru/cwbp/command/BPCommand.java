package ru.cwbp.command;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import ru.cwbp.CWBattlePassPlugin;
import ru.cwbp.data.PlayerData;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class BPCommand implements CommandExecutor, TabCompleter {
    private static final String ADMIN_PERMISSION = "cwbp.admin";
    private final CWBattlePassPlugin plugin;

    public BPCommand(CWBattlePassPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player player) {
                plugin.getMenus().openMain(player, 0);
                plugin.sendMessage(player, "menu.opened");
            } else {
                plugin.sendMessage(sender, "command.player-only");
            }
            return true;
        }

        String sub = args[0].toLowerCase();
        switch (sub) {
            case "quests" -> {
                if (sender instanceof Player player) {
                    plugin.getMenus().openQuests(player);
                    plugin.sendMessage(player, "menu.quests-opened");
                } else {
                    plugin.sendMessage(sender, "command.player-only");
                }
            }
            case "balance" -> balance(sender, args);
            case "give", "take", "set" -> changeBalance(sender, args, sub);
            case "reset" -> reset(sender, args);
            case "wipe" -> wipe(sender, args);
            case "reload" -> reload(sender, args);
            default -> plugin.sendMessage(sender, "command.help");
        }
        return true;
    }

    private void balance(CommandSender sender, String[] args) {
        if (args.length > 2) {
            plugin.sendMessage(sender, "balance.usage");
            return;
        }

        PlayerData data;
        if (args.length == 1) {
            if (!(sender instanceof Player player)) {
                plugin.sendMessage(sender, "balance.console-usage");
                return;
            }
            data = plugin.getData(player);
        } else {
            if (!sender.hasPermission(ADMIN_PERMISSION)) {
                plugin.sendMessage(sender, "command.no-permission");
                return;
            }
            data = findTarget(sender, args[1]);
            if (data == null) {
                return;
            }
        }

        plugin.sendMessage(sender, "balance.value", Map.of(
                "player", data.getName(),
                "balance", Long.toString(data.getBalance())
        ));
    }

    private void changeBalance(CommandSender sender, String[] args, String operation) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (args.length != 3) {
            plugin.sendMessage(sender, "balance.change-usage", Map.of("operation", operation));
            return;
        }

        PlayerData data = findTarget(sender, args[1]);
        if (data == null) {
            return;
        }

        long amount;
        try {
            amount = Long.parseLong(args[2]);
        } catch (NumberFormatException exception) {
            plugin.sendMessage(sender, "command.invalid-number");
            return;
        }

        if (amount < 0 || (operation.equals("give") || operation.equals("take")) && amount == 0) {
            plugin.sendMessage(sender, "command.positive-number");
            return;
        }

        switch (operation) {
            case "give" -> plugin.addBattleXp(data, amount);
            case "take" -> {
                if (!plugin.takeBattleXp(data, amount)) {
                    plugin.sendMessage(sender, "balance.not-enough");
                    return;
                }
            }
            case "set" -> plugin.setBattleXp(data, amount);
        }

        plugin.saveData(data);
        plugin.sendMessage(sender, "balance.changed", Map.of(
                "player", data.getName(),
                "balance", Long.toString(data.getBalance()),
                "amount", Long.toString(amount),
                "operation", operation
        ));

        Player online = Bukkit.getPlayer(data.getUuid());
        if (online != null) {
            plugin.sendMessage(online, "balance.changed-player", Map.of(
                    "balance", Long.toString(data.getBalance()),
                    "amount", Long.toString(amount),
                    "operation", operation
            ));
        }
    }

    private void reset(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (args.length != 2) {
            plugin.sendMessage(sender, "reset.usage");
            return;
        }

        PlayerData data = findTarget(sender, args[1]);
        if (data == null) {
            return;
        }

        data.resetSeason();
        Player online = Bukkit.getPlayer(data.getUuid());
        if (online != null) {
            plugin.getQuests().ensureQuests(online, data);
        }
        plugin.saveData(data);
        plugin.sendMessage(sender, "reset.done", Map.of("player", data.getName()));
    }

    private void wipe(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (args.length != 1) {
            plugin.sendMessage(sender, "wipe.usage");
            return;
        }

        plugin.wipeSeason();
        Bukkit.getOnlinePlayers().forEach(player -> plugin.sendMessage(player, "wipe.broadcast"));
        plugin.sendMessage(sender, "wipe.done");
    }

    private void reload(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (args.length != 1) {
            plugin.sendMessage(sender, "reload.usage");
            return;
        }

        plugin.reloadPluginConfig();
        plugin.sendMessage(sender, "reload.done");
    }

    private PlayerData findTarget(CommandSender sender, String name) {
        Optional<UUID> uuid = plugin.findPlayerUuid(name);
        if (uuid.isEmpty()) {
            plugin.sendMessage(sender, "player.not-found", Map.of("player", name));
            return null;
        }
        Player online = Bukkit.getPlayer(uuid.get());
        return plugin.getData(uuid.get(), online == null ? name : online.getName());
    }

    private boolean requireAdmin(CommandSender sender) {
        if (sender.hasPermission(ADMIN_PERMISSION)) {
            return true;
        }
        plugin.sendMessage(sender, "command.no-permission");
        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> options = List.of("quests", "balance", "give", "take", "set", "reset", "wipe", "reload");
            String prefix = args[0].toLowerCase();
            return options.stream().filter(option -> option.startsWith(prefix)).toList();
        }
        if (args.length == 2 && List.of("balance", "give", "take", "set", "reset").contains(args[0].toLowerCase())) {
            List<String> names = new ArrayList<>();
            for (Player player : Bukkit.getOnlinePlayers()) {
                names.add(player.getName());
            }
            String prefix = args[1].toLowerCase();
            return names.stream().filter(name -> name.toLowerCase().startsWith(prefix)).toList();
        }
        return List.of();
    }
}