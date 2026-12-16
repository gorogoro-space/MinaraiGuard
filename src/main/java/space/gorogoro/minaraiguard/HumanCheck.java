package space.gorogoro.minaraiguard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.scheduler.BukkitTask;

import java.net.InetSocketAddress;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 人間確認(荒らし対策)。初めて参加した人と、確認待ちの記録が残っている人に、
 * 指定した色のブロックを選ばせる。合格するまでチャット・コマンド・移動などを止める(CheckListener・ChatGuard)。
 * 失敗・時間切れはキックのみで、BAN はしない。
 *
 * 状態はメインスレッドで変更する。非同期のチャットイベントから読む「確認中か」だけは並行安全なセットで持つ。
 * PlugMan での再読み込みに備え、static に持つのは色の一覧などの定数だけにする。
 */
final class HumanCheck {

    /** 候補の色(コンクリート)と、日本語・英語の色名 */
    record ColorChoice(Material material, String name, String english) {
        /** 相手の言語に合わせた色名(日本語以外の人には英語) */
        String nameFor(Player p) {
            return Messenger.isJapanese(p) ? name : english;
        }
    }

    /** 1 回分の出題。slots はチェストの画面での各候補の位置(choices と同じ順) */
    record Challenge(long id, List<ColorChoice> choices, ColorChoice answer, List<Integer> slots) {
    }

    static final List<ColorChoice> COLORS = List.of(
            new ColorChoice(Material.RED_CONCRETE, "赤", "Red"),
            new ColorChoice(Material.BLUE_CONCRETE, "青", "Blue"),
            new ColorChoice(Material.GREEN_CONCRETE, "緑", "Green"),
            new ColorChoice(Material.YELLOW_CONCRETE, "黄色", "Yellow"),
            new ColorChoice(Material.WHITE_CONCRETE, "白", "White"),
            new ColorChoice(Material.ORANGE_CONCRETE, "オレンジ", "Orange"),
            new ColorChoice(Material.PURPLE_CONCRETE, "紫", "Purple"));

    static final int CHEST_SIZE = 27;
    // Java 版は画面の後ろでチャット・タイトルが暗くなるため、タイトルが消えるころ(4 秒後)に開く
    private static final long OPEN_DELAY_TICKS = 80L;
    private static final long REOPEN_DELAY_TICKS = 40L; // 2秒
    private static final long KICK_DELAY_TICKS = 10L; // 画面を閉じてから 0.5 秒後にキックする
    private static final long WELCOME_DELAY_TICKS = 20L; // 成功メッセージと重ならないよう 1 秒空ける
    private static final long LOCKED_NOTICE_INTERVAL_MS = 1000L;

    /** 確認中の 1 人分の状態(メインスレッド専用) */
    private static final class Session {
        final long startedAt = System.currentTimeMillis();
        final boolean bedrock;
        int failures;
        Challenge challenge; // 回答を受け付けている出題。判定した時点で null にする
        BukkitTask timeout;
        BukkitTask pending; // 画面を開く・開き直す予約
        long lastLockedNotice;

        Session(boolean bedrock) {
            this.bedrock = bedrock;
        }

        void cancelTasks() {
            if (timeout != null) timeout.cancel();
            if (pending != null) pending.cancel();
            timeout = null;
            pending = null;
        }
    }

    private final MinaraiGuard plugin;
    private final SecureRandom random = new SecureRandom();
    private final Map<UUID, Session> sessions = new HashMap<>();
    /** 確認中の人。非同期のチャットイベントからも読む */
    private final Set<UUID> checking = ConcurrentHashMap.newKeySet();
    private final ChestPrompt chest;
    /** Floodgate があるときだけ作る(無いと Floodgate のクラスが見つからないため) */
    private final BedrockFormPrompt form;
    private long nextChallengeId;

    HumanCheck(MinaraiGuard plugin) {
        this.plugin = plugin;
        this.chest = new ChestPrompt(plugin);
        this.form = Bukkit.getPluginManager().isPluginEnabled("floodgate") ? new BedrockFormPrompt(plugin, this) : null;
    }

    // ================================================================
    //  判定
    // ================================================================

    /** ログイン時に確認が必要か。初めて参加した人か、確認待ちの記録が残っている人 */
    boolean needsCheck(Player p) {
        if (p.hasPermission(Perms.HUMANCHECK_BYPASS)) return false;
        return !p.hasPlayedBefore() || plugin.placements().isPendingCheck(p.getUniqueId());
    }

    /** 確認中か(非同期のスレッドからも呼べる) */
    boolean isChecking(UUID id) {
        return checking.contains(id);
    }

    int checkingCount() {
        return checking.size();
    }

    List<String> checkingNames() {
        List<String> names = new ArrayList<>();
        for (UUID id : sessions.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) names.add(p.getName());
        }
        return names;
    }

    /** このインスタンスが今のものか(PlugMan で読み込み直されたあとの、古い処理を無視するため) */
    boolean isCurrent() {
        return plugin.isEnabled() && plugin.humanCheck() == this;
    }

    // ================================================================
    //  確認の開始・終了
    // ================================================================

    /** 確認を(最初から)始める */
    void start(Player p) {
        UUID id = p.getUniqueId();
        Session old = sessions.remove(id);
        if (old != null) old.cancelTasks();
        plugin.placements().addPendingCheck(id);

        Session s = new Session(form != null && form.isBedrock(p));
        sessions.put(id, s);
        checking.add(id);
        plugin.getLogger().info("人間確認を開始: " + p.getName() + " " + id + " " + ip(p) + " " + (s.bedrock ? "統合版" : "Java版") + " 言語:" + p.locale());

        // チャットログを汚さないよう、案内は画面中央のタイトルだけで出す(チャットは合格後のようこそだけ)
        Messenger m = plugin.messenger();
        title(p, m.renderFor(p, "check-title"), m.renderFor(p, "check-subtitle"));

        s.timeout = later(() -> timeout(id), plugin.settings().checkTimeoutSeconds * 20L);
        s.pending = later(() -> openNew(id), OPEN_DELAY_TICKS);
    }

    /** ログアウト時。状態を片付ける(確認待ちの記録は残すので、次のログインでもう一度確認する) */
    void quit(UUID id) {
        Session s = sessions.remove(id);
        if (s != null) s.cancelTasks();
        checking.remove(id);
    }

    /** オンラインのプレイヤーを判定し直す(起動時・PlugMan での読み込み時)。確認待ちの人は最初からやり直す */
    void resumeOnlinePlayers() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!p.hasPermission(Perms.HUMANCHECK_BYPASS) && plugin.placements().isPendingCheck(p.getUniqueId())) {
                start(p);
            }
        }
    }

    /** 無効化時。確認の画面を閉じ、確認中の人に一時中断を知らせる */
    void shutdown() {
        for (Map.Entry<UUID, Session> e : sessions.entrySet()) {
            e.getValue().cancelTasks();
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null) continue;
            // 閉じないと、イベントの監視が外れたあとに画面からアイテムを取り出せてしまう
            ChestPrompt.closeIfOpen(p);
            actionBar(p, "check-suspended");
        }
        sessions.clear();
        checking.clear();
    }

    /** /minarai humancheck approve。確認中ならその場で合格にする */
    void approve(Player p) {
        Session s = sessions.get(p.getUniqueId());
        if (s != null) {
            pass(p, s, "管理者が承認");
        } else {
            plugin.placements().removePendingCheck(p.getUniqueId());
        }
    }

    /** /minarai humancheck reset。確認待ちにして、次のログインで確認させる */
    void reset(UUID id) {
        plugin.placements().addPendingCheck(id);
    }

    // ================================================================
    //  回答
    // ================================================================

    /** 候補を選んだ(チェストの画面・統合版のフォームの両方から呼ぶ。メインスレッド) */
    void answer(Player p, long challengeId, ColorChoice picked) {
        Session s = sessions.get(p.getUniqueId());
        if (s == null || s.challenge == null || s.challenge.id() != challengeId) return; // 古い出題・判定済み
        Challenge c = s.challenge;
        s.challenge = null; // 二重クリックで 2 回判定しないよう、ここで確定させる

        if (picked.equals(c.answer())) {
            pass(p, s, null);
            return;
        }
        s.failures++;
        int left = plugin.settings().checkMaxFailures - s.failures;
        if (left <= 0) {
            kick(p, s, "check-kick-failed", "不正解が上限に達したためキック");
            return;
        }
        // 不正解は、出し直した画面のタイトル(統合版はフォームの本文)で知らせる。
        // 色と配置を変えて出し直す(画面の操作はイベントの中で行わず、次の tick に回す)
        UUID id = p.getUniqueId();
        if (s.pending != null) s.pending.cancel();
        s.pending = later(() -> openNew(id), 1L);
    }

    /** 画面・フォームが閉じられた。回答前なら 2 秒後に同じ出題で開き直す */
    void closed(Player p, long challengeId) {
        Session s = sessions.get(p.getUniqueId());
        if (s == null || s.challenge == null || s.challenge.id() != challengeId) return;
        UUID id = p.getUniqueId();
        if (s.pending != null) s.pending.cancel();
        s.pending = later(() -> reopen(id, challengeId), REOPEN_DELAY_TICKS);
    }

    private void pass(Player p, Session s, String note) {
        UUID id = p.getUniqueId();
        s.cancelTasks();
        sessions.remove(id);
        checking.remove(id);
        plugin.placements().removePendingCheck(id);
        long seconds = (System.currentTimeMillis() - s.startedAt) / 1000L;
        plugin.getLogger().info("人間確認に合格: " + p.getName() + " " + seconds + "秒" + (note == null ? "" : "(" + note + ")"));

        later(() -> ChestPrompt.closeIfOpen(p), 1L);
        Messenger m = plugin.messenger();
        // 合格は画面中央のタイトルで知らせる(画面を閉じたあとなので読める)
        title(p, m.renderFor(p, "check-success"), m.renderFor(p, "check-success-subtitle"));
        // 見習いの案内は、確認が終わってから出す(合格の知らせと重ならないよう少し空ける)
        later(() -> {
            if (p.isOnline() && plugin.apprentices().isApprentice(p)) m.welcome(p);
        }, WELCOME_DELAY_TICKS);
    }

    private void timeout(UUID id) {
        Session s = sessions.get(id);
        Player p = Bukkit.getPlayer(id);
        if (s == null || p == null) return;
        kick(p, s, "check-kick-timeout", "時間切れのためキック");
    }

    /**
     * キックする(BAN はしない)。確認待ちの記録は残るので、再参加すれば再挑戦できる。
     * 画面を開いたまま・クリックの直後にキックすると、Java 版でキックの理由が表示されず
     * 「Connection Lost」になることがあったため、先に画面を閉じ、少し待ってからキックする。
     * 待つ間も確認中の制限は続ける(checking はキックするまで残す)
     */
    private void kick(Player p, Session s, String key, String log) {
        UUID id = p.getUniqueId();
        s.cancelTasks();
        sessions.remove(id); // これ以降の回答・開き直しは受け付けない
        plugin.getLogger().info("人間確認: " + log + ": " + p.getName() + " " + id + " " + ip(p));
        Component reason = plugin.messenger().renderFor(p, key);
        later(() -> ChestPrompt.closeIfOpen(p), 1L);
        later(() -> {
            checking.remove(id);
            if (p.isOnline()) p.kick(reason == null ? Component.empty() : BedrockSupport.adapt(p, reason));
        }, KICK_DELAY_TICKS);
    }

    // ================================================================
    //  画面
    // ================================================================

    private void openNew(UUID id) {
        Session s = sessions.get(id);
        Player p = Bukkit.getPlayer(id);
        if (s == null || p == null) return;
        s.pending = null;
        s.challenge = newChallenge();
        show(p, s);
    }

    private void reopen(UUID id, long challengeId) {
        Session s = sessions.get(id);
        Player p = Bukkit.getPlayer(id);
        if (s == null || p == null || s.challenge == null || s.challenge.id() != challengeId) return;
        s.pending = null;
        show(p, s);
    }

    private void show(Player p, Session s) {
        if (s.bedrock && form != null) {
            form.open(p, s.challenge, wrongLeft(s));
        } else {
            chest.open(p, s.challenge, wrongLeft(s));
        }
    }

    /** 不正解のあとなら残りの回数、まだ間違えていなければ 0(画面に不正解の知らせを出すかどうかに使う) */
    private int wrongLeft(Session s) {
        return s.failures > 0 ? Math.max(0, plugin.settings().checkMaxFailures - s.failures) : 0;
    }

    /** 7 色から choices 個を選び、そのうち 1 つを正解にする。チェストの画面での位置も決める */
    private Challenge newChallenge() {
        List<ColorChoice> pool = new ArrayList<>(COLORS);
        Collections.shuffle(pool, random);
        List<ColorChoice> choices = List.copyOf(pool.subList(0, plugin.settings().checkChoices));
        ColorChoice answer = choices.get(random.nextInt(choices.size()));
        List<Integer> allSlots = new ArrayList<>();
        for (int i = 0; i < CHEST_SIZE; i++) allSlots.add(i);
        Collections.shuffle(allSlots, random);
        return new Challenge(++nextChallengeId, choices, answer, List.copyOf(allSlots.subList(0, choices.size())));
    }

    // ================================================================
    //  確認中の操作の制限
    // ================================================================

    /** 制限にかかったときのアクションバー(移動などで連続しないよう 1 秒に 1 回) */
    void notifyLocked(Player p) {
        Session s = sessions.get(p.getUniqueId());
        if (s == null) return;
        long now = System.currentTimeMillis();
        if (now - s.lastLockedNotice < LOCKED_NOTICE_INTERVAL_MS) return;
        s.lastLockedNotice = now;
        actionBar(p, "check-locked");
    }

    /** アクションバーに出す(非同期のチャットイベントからも呼べる) */
    void actionBar(Player p, String key) {
        Component c = plugin.messenger().renderFor(p, key);
        if (c != null) p.sendActionBar(BedrockSupport.adapt(p, c));
    }

    /** 画面中央のタイトルとサブタイトル(どちらも null なら出さない) */
    private static void title(Player p, Component title, Component sub) {
        if (title == null && sub == null) return;
        p.showTitle(Title.title(
                title == null ? Component.empty() : BedrockSupport.adapt(p, title),
                sub == null ? Component.empty() : BedrockSupport.adapt(p, sub),
                Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(4), Duration.ofSeconds(1))));
    }

    // ================================================================
    //  補助
    // ================================================================

    /** 予約タスク。実行時にこのインスタンスが古くなっていれば何もしない */
    private BukkitTask later(Runnable r, long ticks) {
        try {
            return Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (isCurrent()) r.run();
            }, ticks);
        } catch (IllegalPluginAccessException ex) {
            return null; // 停止処理中
        }
    }

    private static String ip(Player p) {
        InetSocketAddress a = p.getAddress();
        return a == null || a.getAddress() == null ? "-" : a.getAddress().getHostAddress();
    }
}
