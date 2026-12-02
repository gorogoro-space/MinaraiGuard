package space.gorogoro.minaraiguard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * 統合版のプレイヤーかどうかの判定と、統合版向けの表示の調整。
 * Floodgate があれば Floodgate、無ければ Geyser-Spigot の API で判定する(どちらも softdepend)。
 * PlugMan で読み込み直されても動くよう、状態は持たず、呼ばれるたびにプラグインの有無を確かめる。
 */
final class BedrockSupport {

    /** 統合版のフォントに ▶ が無いため、» に置き換える */
    private static final TextReplacementConfig ARROW = TextReplacementConfig.builder()
            .matchLiteral("▶").replacement("»").build();

    private BedrockSupport() {
    }

    static boolean isBedrock(Player p) {
        if (Bukkit.getPluginManager().isPluginEnabled("floodgate")) return FloodgateHook.isBedrock(p.getUniqueId());
        if (Bukkit.getPluginManager().isPluginEnabled("Geyser-Spigot")) return GeyserHook.isBedrock(p.getUniqueId());
        return false;
    }

    /** 相手が統合版なら、表示できない文字を置き換える */
    static Component adapt(CommandSender to, Component c) {
        if (c == null || !(to instanceof Player p) || !isBedrock(p)) return c;
        return c.replaceText(ARROW);
    }
}
