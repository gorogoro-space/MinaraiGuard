package space.gorogoro.minaraiguard;

import org.bukkit.Bukkit;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerEvent;

/**
 * 古いチャットイベント(AsyncPlayerChatEvent)で、確認中の人の発言を止める。
 *
 * Paper は発言ごとに、古いイベントを最後まで処理してから新しいイベント(AsyncChatEvent)を出す。
 * 古いイベントで受け取るプラグイン(LunaChat のチャンネル、Web マップへの転送など)には、
 * 新しいイベントで止めても止まっていない発言として届くため、古いイベントでも止める。
 *
 * 古いイベントは非推奨で、将来消される可能性がある。消されても起動や人間確認が止まらないよう、
 * 型をコードに書かず、名前でクラスを探して、あるときだけ登録する(無ければ新しいイベントだけで止める)。
 * 古いイベントが消えれば、それを受け取るプラグインも無くなるので、新しいイベントだけで足りる。
 */
final class ChatGuard {

    private static final String LEGACY_CHAT_EVENT = "org.bukkit.event.player.AsyncPlayerChatEvent";

    private final MinaraiGuard plugin;
    /** 登録の目印(外すときに使う) */
    private final Listener marker = new Listener() {
    };

    ChatGuard(MinaraiGuard plugin) {
        this.plugin = plugin;
    }

    void register() {
        Class<? extends Event> type;
        try {
            type = Class.forName(LEGACY_CHAT_EVENT).asSubclass(Event.class);
        } catch (ClassNotFoundException | ClassCastException ex) {
            plugin.getLogger().info("古いチャットイベントが無いため、新しいチャットイベントだけで確認中の発言を止めます");
            return;
        }
        try {
            Bukkit.getPluginManager().registerEvent(type, marker, EventPriority.LOWEST, (listener, event) -> {
                // 非同期のスレッドから呼ばれる。確認中かどうかは並行安全なセットで見る
                if (!type.isInstance(event)) return;
                if (!(event instanceof Cancellable c) || !(event instanceof PlayerEvent pe)) return;
                HumanCheck check = plugin.humanCheck();
                if (check != null && check.isChecking(pe.getPlayer().getUniqueId())) c.setCancelled(true);
            }, plugin, false);
        } catch (RuntimeException | LinkageError ex) {
            plugin.getLogger().warning("古いチャットイベントに登録できないため、新しいチャットイベントだけで確認中の発言を止めます: " + ex);
        }
    }

    void unregister() {
        HandlerList.unregisterAll(marker);
    }
}
