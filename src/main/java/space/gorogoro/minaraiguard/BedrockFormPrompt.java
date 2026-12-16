package space.gorogoro.minaraiguard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.geysermc.cumulus.form.SimpleForm;
import org.geysermc.floodgate.api.FloodgateApi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 統合版の人間確認の画面(Floodgate のフォーム。ボタンの一覧)。
 * Floodgate が有効なときだけ作ること(無いと Floodgate・Cumulus のクラスが見つからない)。
 * フォームの結果は Floodgate のスレッドから呼ばれるので、メインスレッドへ回してから判定する。
 */
final class BedrockFormPrompt {

    private final MinaraiGuard plugin;
    private final HumanCheck check;

    BedrockFormPrompt(MinaraiGuard plugin, HumanCheck check) {
        this.plugin = plugin;
        this.check = check;
    }

    boolean isBedrock(Player p) {
        return FloodgateApi.getInstance().isFloodgatePlayer(p.getUniqueId());
    }

    /** @param wrongLeft 不正解のあとなら残りの回数(本文の先頭で知らせる。チャットはフォームの後ろで見にくいため)、それ以外は 0 */
    void open(Player p, HumanCheck.Challenge c, int wrongLeft) {
        Messenger m = plugin.messenger();
        // ボタンの並びは、出題ごとにランダム(候補はすでにシャッフル済みだが、念のため並べ替える)
        List<HumanCheck.ColorChoice> buttons = new ArrayList<>(c.choices());
        Collections.shuffle(buttons);

        String content = text(m.renderFor(p, "check-form-content", Placeholder.unparsed("color", c.answer().nameFor(p))));
        if (wrongLeft > 0) {
            String wrong = text(m.renderFor(p, "check-form-wrong", Placeholder.unparsed("left", String.valueOf(wrongLeft))));
            if (!wrong.isEmpty()) content = wrong + "\n" + content;
        }
        SimpleForm.Builder b = SimpleForm.builder()
                .title(text(m.renderFor(p, "check-form-title")))
                .content(content);
        for (HumanCheck.ColorChoice choice : buttons) b.button(choice.nameFor(p));

        UUID id = p.getUniqueId();
        long challengeId = c.id();
        b.validResultHandler(response -> sync(id, player -> {
            int index = response.clickedButtonId();
            if (index < 0 || index >= buttons.size()) {
                check.closed(player, challengeId);
            } else {
                check.answer(player, challengeId, buttons.get(index));
            }
        }));
        b.closedOrInvalidResultHandler(() -> sync(id, player -> check.closed(player, challengeId)));

        FloodgateApi.getInstance().sendForm(id, b.build());
    }

    /** Floodgate のスレッドから、メインスレッドへ回す。プラグインが無効・読み込み直し後なら何もしない */
    private void sync(UUID id, Consumer<Player> action) {
        if (!check.isCurrent()) return;
        try {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!check.isCurrent()) return;
                Player p = Bukkit.getPlayer(id);
                if (p != null) action.accept(p);
            });
        } catch (IllegalPluginAccessException ignored) {
            // 停止処理中
        }
    }

    /** フォームは文字列しか表示できないため、§ の色コードの文字列にする */
    private static String text(Component c) {
        return c == null ? "" : LegacyComponentSerializer.legacySection().serialize(c);
    }
}
