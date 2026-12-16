package space.gorogoro.minaraiguard;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** /minarai [reload|setgate [nether|okome]|test on|off|humancheck approve|reset 名前|humancheck status] */
final class MinaraiCommand implements TabExecutor {

    private final MinaraiGuard plugin;

    MinaraiCommand(MinaraiGuard plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Messenger m = plugin.messenger();
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission(Perms.ADMIN)) {
                m.chat(sender, m.render("no-permission"));
                return true;
            }
            String error = plugin.reloadSettings();
            if (error == null) m.chat(sender, m.render("reload-success"));
            else m.chat(sender, m.render("reload-failed", Placeholder.unparsed("error", error)));
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("setgate")) {
            if (!sender.hasPermission(Perms.ADMIN)) {
                m.chat(sender, m.render("no-permission"));
                return true;
            }
            if (!(sender instanceof Player p)) {
                m.chat(sender, m.render("player-only"));
                return true;
            }
            if (args.length > 1 && args[1].equalsIgnoreCase("nether")) {
                setGate(sender, p.getLocation(), "resource-nether-gate", "setgate-nether-success");
            } else if (args.length > 1 && args[1].equalsIgnoreCase("okome")) {
                setGate(sender, p.getLocation(), "okome-gate", "setgate-okome-success");
            } else {
                setGate(sender, p.getLocation(), "resource-gate", "setgate-success");
            }
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("test")) {
            if (!sender.hasPermission(Perms.ADMIN)) {
                m.chat(sender, m.render("no-permission"));
                return true;
            }
            if (!(sender instanceof Player p)) {
                m.chat(sender, m.render("player-only"));
                return true;
            }
            // 自分を見習いとして扱う(test-minutes 分プレイするか、解除するまで続く)。exempt・bypass より優先する
            if (args.length > 1 && args[1].equalsIgnoreCase("on")) {
                plugin.apprentices().startTest(p);
                m.chat(p, m.render("test-on", Placeholder.unparsed("minutes", String.valueOf(plugin.settings().testMinutes))));
            } else if (args.length > 1 && args[1].equalsIgnoreCase("off")) {
                plugin.apprentices().endTest(p);
                m.chat(p, m.render("test-off"));
            } else {
                m.chat(p, m.render("test-usage"));
            }
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("humancheck")) {
            if (!sender.hasPermission(Perms.ADMIN)) {
                m.chat(sender, m.render("no-permission"));
                return true;
            }
            humanCheck(sender, args);
            return true;
        }
        if (!(sender instanceof Player p)) {
            m.chat(sender, m.render("player-only"));
            return true;
        }
        m.status(p);
        return true;
    }

    /** /minarai humancheck approve 名前|reset 名前|status(コンソールからも使える) */
    private void humanCheck(CommandSender sender, String[] args) {
        Messenger m = plugin.messenger();
        HumanCheck check = plugin.humanCheck();
        String sub = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (sub.equals("status")) {
            m.chat(sender, m.render("humancheck-status",
                    Placeholder.unparsed("checking", String.valueOf(check.checkingCount())),
                    Placeholder.unparsed("pending", String.valueOf(plugin.placements().pendingCheckCount()))));
            return;
        }
        if (args.length < 3 || !(sub.equals("approve") || sub.equals("reset"))) {
            m.chat(sender, m.render("humancheck-usage"));
            return;
        }
        // 統合版の名前には Floodgate の接頭辞(「.」など)が付くので、入力をそのまま完全一致で探す
        String name = args[2];
        if (sub.equals("approve")) {
            Player target = Bukkit.getPlayerExact(name);
            if (target == null) {
                m.chat(sender, m.render("humancheck-not-found", Placeholder.unparsed("player", name)));
                return;
            }
            check.approve(target);
            m.chat(sender, m.render("humancheck-approved", Placeholder.unparsed("player", target.getName())));
            return;
        }
        Player online = Bukkit.getPlayerExact(name);
        // オフラインの人は、サーバーが名前を覚えている場合だけ(Mojang への問い合わせはしない)
        OfflinePlayer target = online != null ? online : Bukkit.getOfflinePlayerIfCached(name);
        if (target == null) {
            m.chat(sender, m.render("humancheck-not-found", Placeholder.unparsed("player", name)));
            return;
        }
        check.reset(target.getUniqueId());
        String shown = target.getName() == null ? name : target.getName();
        m.chat(sender, m.render("humancheck-reset", Placeholder.unparsed("player", shown)));
    }

    /** 現在地と向きを資源ゲート(path)の移動先として config.yml に保存する */
    private void setGate(CommandSender sender, Location l, String path, String successKey) {
        Messenger m = plugin.messenger();
        FileConfiguration c = plugin.getConfig();
        c.set(path + ".world", l.getWorld().getName());
        c.set(path + ".x", round(l.getX(), 100));
        c.set(path + ".y", round(l.getY(), 100));
        c.set(path + ".z", round(l.getZ(), 100));
        c.set(path + ".yaw", round(l.getYaw(), 10));
        c.set(path + ".pitch", round(l.getPitch(), 10));
        plugin.saveConfig();
        String error = plugin.reloadSettings();
        if (error == null) m.chat(sender, m.render(successKey));
        else m.chat(sender, m.render("reload-failed", Placeholder.unparsed("error", error)));
    }

    private static double round(double v, int scale) {
        return Math.round(v * scale) / (double) scale;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission(Perms.ADMIN)) return List.of();
        if (args.length == 1) {
            String input = args[0].toLowerCase();
            return Stream.of("reload", "setgate", "test", "humancheck").filter(c -> c.startsWith(input)).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("humancheck")) {
            String input = args[1].toLowerCase(Locale.ROOT);
            return Stream.of("approve", "reset", "status").filter(c -> c.startsWith(input)).toList();
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("humancheck")) {
            String input = args[2].toLowerCase(Locale.ROOT);
            List<String> names;
            if (args[1].equalsIgnoreCase("approve")) {
                names = plugin.humanCheck().checkingNames();
            } else if (args[1].equalsIgnoreCase("reset")) {
                names = Bukkit.getOnlinePlayers().stream().map(Player::getName).toList();
            } else {
                return List.of();
            }
            return names.stream().filter(n -> n.toLowerCase(Locale.ROOT).startsWith(input)).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("setgate")) {
            String input = args[1].toLowerCase();
            return Stream.of("nether", "okome").filter(c -> c.startsWith(input)).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("test")) {
            String input = args[1].toLowerCase();
            return Stream.of("on", "off").filter(c -> c.startsWith(input)).toList();
        }
        return List.of();
    }
}
