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
import java.util.Optional;
import java.util.UUID;

public final class BPCommand implements CommandExecutor, TabCompleter {
    private static final String ADMIN_PERMISSION = "anarchybp.admin";
    private final CWBattlePassPlugin plugin;

    public BPCommand(CWBattlePassPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (sender instanceof Player player) {
                plugin.getMenus().openMain(player, 0);
            } else {
                sender.sendMessage("Эта команда доступна только игроку.");
            }
            return true;
        }

        String sub = args[0].toLowerCase();
        switch (sub) {
            case "quests" -> {
                if (sender instanceof Player player) {
                    plugin.getMenus().openQuests(player);
                } else {
                    sender.sendMessage("Эта команда доступна только игроку.");
                }
            }
            case "balance" -> balance(sender, args);
            case "give", "take", "set" -> changeBalance(sender, args, sub);
            case "reset" -> reset(sender, args);
            case "wipe" -> wipe(sender, args);
            case "reload" -> reload(sender, args);
            default -> sender.sendMessage(CWBattlePassPlugin.color(
                    "&cИспользование: /bp [quests|balance|give|take|set|reset|wipe|reload]"));
        }
        return true;
    }

    private void balance(CommandSender sender, String[] args) {
        if (args.length > 2) {
            sender.sendMessage(CWBattlePassPlugin.color("&cИспользование: /bp balance [игрок]"));
            return;
        }
        PlayerData data;
        if (args.length == 1) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Укажите игрока: /bp balance <игрок>");
                return;
            }
            data = plugin.getData(player);
        } else {
            if (!sender.hasPermission(ADMIN_PERMISSION)) {
                sender.sendMessage(CWBattlePassPlugin.color("&cНедостаточно прав."));
                return;
            }
            data = findTarget(sender, args[1]);
            if (data == null) {
                return;
            }
        }
        sender.sendMessage(CWBattlePassPlugin.color("&b" + data.getName()
                + " &7имеет &e" + data.getBalance() + " &7Боевого опыта."));
    }

    private void changeBalance(CommandSender sender, String[] args, String operation) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (args.length != 3) {
            sender.sendMessage(CWBattlePassPlugin.color("&cИспользование: /bp " + operation
                    + " <игрок> <количество>"));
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
            sender.sendMessage(CWBattlePassPlugin.color("&cКоличество должно быть целым числом."));
            return;
        }
        if (amount < 0 || (operation.equals("give") || operation.equals("take")) && amount == 0) {
            sender.sendMessage(CWBattlePassPlugin.color("&cКоличество должно быть положительным."));
            return;
        }

        switch (operation) {
            case "give" -> plugin.addBattleXp(data, amount);
            case "take" -> {
                if (!plugin.takeBattleXp(data, amount)) {
                    sender.sendMessage(CWBattlePassPlugin.color("&cНедостаточно Боевого опыта."));
                    return;
                }
            }
            case "set" -> plugin.setBattleXp(data, amount);
        }
        plugin.saveData(data);
        sender.sendMessage(CWBattlePassPlugin.color("&aБаланс игрока &f" + data.getName()
                + " &aтеперь: &b" + data.getBalance() + " &aБоевого опыта."));
        Player online = Bukkit.getPlayer(data.getUuid());
        if (online != null) {
            online.sendMessage(CWBattlePassPlugin.color("&eВаш баланс Боевого опыта: &b" + data.getBalance()));
        }
    }

    private void reset(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (args.length != 2) {
            sender.sendMessage(CWBattlePassPlugin.color("&cИспользование: /bp reset <игрок>"));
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
        sender.sendMessage(CWBattlePassPlugin.color("&aПрогресс Боевого Пропуска игрока &f"
                + data.getName() + " &aсброшен."));
    }

    private void wipe(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (args.length != 1) {
            sender.sendMessage(CWBattlePassPlugin.color("&cИспользование: /bp wipe"));
            return;
        }
        plugin.wipeSeason();
        Bukkit.broadcastMessage(CWBattlePassPlugin.color("&cБоевой Пропуск полностью сброшен для нового сезона."));
        sender.sendMessage(CWBattlePassPlugin.color("&aДанные всех игроков очищены."));
    }

    private void reload(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (args.length != 1) {
            sender.sendMessage(CWBattlePassPlugin.color("&cИспользование: /bp reload"));
            return;
        }
        plugin.reloadPluginConfig();
        sender.sendMessage(CWBattlePassPlugin.color("&aКонфигурация CW-BattlePass перезагружена."));
    }

    private PlayerData findTarget(CommandSender sender, String name) {
        Optional<UUID> uuid = plugin.findPlayerUuid(name);
        if (uuid.isEmpty()) {
            sender.sendMessage(CWBattlePassPlugin.color("&cИгрок &f" + name + " &cне найден в базе данных."));
            return null;
        }
        Player online = Bukkit.getPlayer(uuid.get());
        return plugin.getData(uuid.get(), online == null ? name : online.getName());
    }

    private boolean requireAdmin(CommandSender sender) {
        if (sender.hasPermission(ADMIN_PERMISSION)) {
            return true;
        }
        sender.sendMessage(CWBattlePassPlugin.color("&cНедостаточно прав."));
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
