package space.gorogoro.minaraiguard;

import org.bukkit.Bukkit;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 見習いの判定。イベントのたびに統計を調べないよう、
 * ログイン時と1分ごとの判定結果をセットに保持しておく。
 * 見習いになった/ログインした時点でその人の設置記録を読み込み、
 * 昇格したら記録を削除する。
 */
final class ApprenticeService {

    private final MinaraiGuard plugin;
    private final Set<UUID> apprentices = new HashSet<>();

    ApprenticeService(MinaraiGuard plugin) {
        this.plugin = plugin;
    }

    boolean isApprentice(Player p) {
        return apprentices.contains(p.getUniqueId());
    }

    /** ログイン時・設定の再読み込み時に呼ぶ */
    void refresh(Player p) {
        UUID id = p.getUniqueId();
        boolean now = qualifies(p);
        boolean was = apprentices.contains(id);
        if (now && !was) {
            apprentices.add(id);
            plugin.placements().loadOwner(id);
        } else if (!now) {
            // 見習いではない人の記録は不要なので削除(残っていなければ何もしない)
            apprentices.remove(id);
            plugin.placements().deleteOwner(id);
            // テストの時間を満たしていれば、テストも終える
            if (isTester(p)) plugin.placements().endTester(id);
        }
    }

    /** /minarai test on。今のプレイ時間から数え直し、test-minutes 分プレイすると昇格する */
    void startTest(Player p) {
        plugin.placements().startTester(p.getUniqueId(), played(p));
        refresh(p);
    }

    /** /minarai test off */
    void endTest(Player p) {
        plugin.placements().endTester(p.getUniqueId());
        refresh(p);
    }

    void refreshAll() {
        for (Player p : Bukkit.getOnlinePlayers()) refresh(p);
    }

    /** ログアウト時。記録は残したままメモリから外す */
    void quit(UUID id) {
        if (apprentices.remove(id)) plugin.placements().unloadOwner(id);
    }

    /** 1分ごとに実行。オンラインの見習いだけを調べる */
    void tick() {
        if (apprentices.isEmpty()) return;
        for (UUID id : List.copyOf(apprentices)) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) {
                quit(id);
                continue;
            }
            if (qualifies(p)) continue;
            apprentices.remove(id);
            plugin.placements().deleteOwner(id);
            // テスト中の人は本物と同じく通知し、テストを終える(exempt を持っていても通知する)
            boolean tester = isTester(p);
            if (tester) plugin.placements().endTester(id);
            if (tester || !p.hasPermission(Perms.EXEMPT)) plugin.messenger().promoted(p);
        }
    }

    String remainingText(Player p) {
        long ticks = isTester(p)
                ? plugin.settings().testTicks - testPlayed(p)
                : plugin.settings().apprenticeTicks - played(p);
        if (ticks <= 0) return "まもなく";
        // PlayTimeRewards の /playtime に合わせて切り捨て、1 分未満は秒で表示する
        long seconds = ticks / 20;
        if (seconds < 60) return seconds + "秒";
        long minutes = seconds / 60;
        if (minutes < 60) return minutes + "分";
        long h = minutes / 60;
        long m = minutes % 60;
        return m == 0 ? h + "時間" : h + "時間" + m + "分";
    }

    /** /minarai test on で見習いとして扱っている人か(exempt・bypass より優先する) */
    boolean isTester(Player p) {
        return plugin.placements().isTester(p.getUniqueId());
    }

    /** スポーン保護を受けない人か。テスト中は bypass を持っていても保護を受ける */
    boolean bypassesSpawn(Player p) {
        return p.hasPermission(Perms.BYPASS) && !isTester(p);
    }

    private boolean qualifies(Player p) {
        if (isTester(p)) return testPlayed(p) < plugin.settings().testTicks;
        return !p.hasPermission(Perms.EXEMPT) && played(p) < plugin.settings().apprenticeTicks;
    }

    /** テスト中の人の、test on からのプレイ時間(tick) */
    private long testPlayed(Player p) {
        UUID id = p.getUniqueId();
        long now = played(p);
        Long base = plugin.placements().testerBase(id);
        if (base == null) {
            // 1.5.0 で test on した人は時点が不明なので、ここから数え始める
            plugin.placements().startTester(id, now);
            return 0L;
        }
        return Math.max(0L, now - base);
    }

    /**
     * プレイ時間(単位は tick)。PlayTimeRewards があれば放置を除いた時間を使い、
     * 無い・止まっているときはバニラの統計(放置を含む)を使う。
     */
    private static long played(Player p) {
        long millis = PlayTimeHook.activeMillis(p.getUniqueId());
        if (millis >= 0L) return millis / 50L;
        return p.getStatistic(Statistic.PLAY_ONE_MINUTE);
    }
}
