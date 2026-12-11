package space.gorogoro.minaraiguard;

import org.bukkit.Bukkit;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.UUID;
import java.util.function.ToLongFunction;

/**
 * PlayTimeRewards(softdepend)から、放置を除いたプレイ時間を取得する。
 * PlayTimeRewards は Bukkit のサービスとして、Java 標準の型 ToLongFunction<UUID>(UUID → ミリ秒)を登録している。
 * お互いのクラスを参照せず、呼ばれるたびに登録を探すので、どちらを PlugMan で読み込み直しても動く。
 */
final class PlayTimeHook {

    private static final String PLUGIN = "PlayTimeRewards";

    private PlayTimeHook() {
    }

    /** 放置を除いたプレイ時間(ミリ秒)。PlayTimeRewards が無い・止まっている・取得できないときは -1 */
    static long activeMillis(UUID id) {
        for (RegisteredServiceProvider<ToLongFunction<UUID>> r : Bukkit.getServicesManager().getRegistrations(serviceType())) {
            // 同じ型をほかのプラグインが登録していることもあるので、PlayTimeRewards のものだけを使う
            if (!PLUGIN.equals(r.getPlugin().getName()) || !r.getPlugin().isEnabled()) continue;
            try {
                return r.getProvider().applyAsLong(id);
            } catch (RuntimeException e) {
                return -1L;
            }
        }
        return -1L;
    }

    @SuppressWarnings("unchecked")
    private static Class<ToLongFunction<UUID>> serviceType() {
        return (Class<ToLongFunction<UUID>>) (Class<?>) ToLongFunction.class;
    }
}
