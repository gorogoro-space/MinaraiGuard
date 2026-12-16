# MinaraiGuard

新規プレイヤーの見習い期間とスポーン地点の保護で、他の人の建築と景観を守る Paper 用プラグイン。
リポジトリ: https://github.com/gorogoro-space/MinaraiGuard (GPL-3.0、公開リポジトリ)

## 作業の進め方(必ず守ること)

- **設計が確定するまで実装しない。** 機能追加や仕様変更は、まず設計案(何を・なぜ・どう変えるか、影響範囲)を提示し、承認を得てからコードを書く。
- 判断が必要な点は、選択肢を示して質問する。勝手に決めない。
- やり取りは日本語で行う。コード内のコメントやメッセージも日本語。
- 変更は必要最小限にする。頼まれていないリファクタリングや機能追加はしない。
- 作業後は、変更・追加・削除したファイルの一覧と変更内容を報告する。
- 仕様を変えたら README.md と CLAUDE.md も合わせて更新する。
- `git push` の前には必ず確認を取る。コミットは意味のある単位で分ける。
- リポジトリへの初回の `git push` の前には、「GitHub で Watch 設定(Custom → Issues・Pull requests・Security alerts)と、Private vulnerability reporting・CodeQL・Secret scanning(Push protection を含む)・Dependabot alerts の有効化はしましたか?」と日本語で確認する。自動 Watch は廃止されており、設定しないと issue や PR の通知が届かない。
- コミットメッセージや PR に `Co-Authored-By: Claude` などの署名を付けない。`.claude/` は Git に入れない(`.git/info/exclude` で除外済み)。
- 実装中に設計の抜けや穴に気づいたら、黙って対処せず報告して相談する。

## 環境

- Paper 1.21.11 / Java 21
- ビルド: `gradlew.bat clean build`(Windows)。「ビルドして」と言われたら常にクリーンビルドする。成果物は `build/libs/`
- パッケージ: `space.gorogoro.minaraiguard`(**すべて小文字**。大文字が混ざると plugin.yml の main と一致せず起動しない)
- plugman load / plugman reload(PlugManX)での読み込みを前提にする。変更のたびに、再読み込みで状態が正しく作り直されるか(オンラインのプレイヤーの再判定、DB の書き込み待ちの保存、タスクの停止、権限・コマンドの登録)を確認する

## 最重要の設計方針

### TPS に影響させない
- 高頻度イベント(BlockFromToEvent、EntityChangeBlockEvent、PlayerInteractEvent など)は、ワールドと座標の整数比較で範囲外なら即座に抜ける
- BlockPhysicsEvent、VehicleMoveEvent など発生頻度が極端に高いイベントは使わない
- メインスレッドでファイルや DB の同期 I/O をしない。未読み込みチャンクを判定のために読み込まない(`getChunkAtAsync`、`teleportAsync` を使う)
- config.yml は起動時・リロード時に一度だけ解析して保持する。ブロックの集合は EnumSet
- 定期タスクは最小限(現状は見習いの昇格チェック 1 分ごとのみ)

### データの保存
- 見習いの設置記録、`/minarai test` でテスト中の人、人間確認の確認待ち(`pending_checks` 表)は `plugins/MinaraiGuard/placements.db`(SQLite、ドライバは Paper 同梱)
- DB の読み書きは専用スレッド `MinaraiGuard-DB` のみ。書き込みはキューに溜めて 1 秒ごとに 1 トランザクションで反映
- 判定はメモリ上のデータだけで行う。見習いのログイン時にその人の記録だけを読み込み、昇格したら記録を削除
- プラグインフォルダ以外には何も書き込まない

### 他プラグインとの役割分担(このプラグインでは扱わない)
- チェスト・看板の保護 → LWC(サーバー立ち上げ当初から導入済み)
- 延焼の防止、TNT による破壊の防止 → 別プラグイン
- 額縁・防具立て → 対象外
- **GSit** の座る操作を妨げないこと。右クリックは「状態が変わるブロック」だけを拒否し、階段などには干渉しない
- **テレポート看板**はバニラの `click_event`(run_command)で動いている。看板の右クリックは絶対にキャンセルしない

## 機能仕様

### 見習い
- プレイ時間が 5 時間未満のプレイヤー。プレイ時間は PlayTimeRewards(softdepend)の放置を除いた合計を、Bukkit のサービス(`ToLongFunction<UUID>`、登録者が PlayTimeRewards のものだけ)で取得する。最後に操作した時刻までの値なので、昇格後に離席の判定で引かれて見習いに戻ることはない。PlayTimeRewards が無い・止まっているときは `Statistic.PLAY_ONE_MINUTE`(放置を含む)。`minarai.exempt` を持つ人は対象外(OP は既定で対象外)
- 対象ワールドは `apprentice.worlds`(メインワールドとメインのネザー `world_nether`。資源ワールドは入れない)
- スポーン外で壊せるもの: 自分が置いたブロック、自分の苗木から育った木、`terrain-blocks`(砂・砂利など。土・草・石は含まない)
- 壊せないもの: 他人の建築、`resource-blocks`(原木・葉・花・鉱石・土・草・石など。スポーン近くや各所に景観保護用の林がある)
- `apprentice.world-blocks` でワールドごとの一覧を持てる。ネザーは `terrain-blocks` なし(自分で置いたブロック以外は壊せない)、ネザーラック・砂利・鉱石・菌類などは `resource-blocks`
- 昇格時はタイトルと効果音で通知
- 溶岩バケツ: `apprentice.lava-deny-worlds`(現在は world のみ)では、見習いは溶岩バケツで溶岩を置けない(ログイン直後の溶岩荒らし対策。汲むことはできる。ディスペンサーなどバケツ以外は対象外)。昇格後のプレイヤーは対象外
  - 案内はアクションバー・チャットとも「溶岩は置けません」だけ。見習い・残り時間・/minarai・/shigen には触れない(昇格すれば使えると読み取れると、昇格後に溶岩荒らしをされるため)
  - 警戒モードの判定に数える(ブロックの破壊と同じスコア)。警戒モード中のチャットは `warning-lava`(リンクなし)、管理者通知は `admin-notify-lava`
  - README には「溶岩バケツには制限があります」程度しか書かない。見習いだけの制限であることを公開の告知・README に書かない

### スポーン保護(全員対象、`minarai.bypass` を除く)
- 範囲: config.yml の `spawn-protection`(必須設定、X・Z と高さの下限 `min-y` で判定)。現在は X:110〜179, Z:226〜295, Y 63 以上。Y 62 以下(地下の共同農場・植林場)は保護せず、通常の見習いのルール。`min-y` が無ければ起動時に 63 で追加して保存する
- 禁止: ブロックの破壊・設置・バケツ、`deny-blocks` の右クリック(リピーター等)、道具による変化(樹皮剥ぎ等)、普通以外のトロッコ設置、書見台の本の取り出し
- 許可: ドア・ボタン・レバー・感圧板・チェスト・看板・ジュークボックス・GSit・書見台を読む・普通のトロッコ
- 昇格後のプレイヤー(見習い以外)は `member-blocks`(既定は `#all_signs`)の設置・破壊ができる。掲示板に看板を貼るため。他人の看板は LWC の自動保護が守るので、このプラグインでは持ち主を判定しない
- プレイヤー以外の変化も防ぐ: 爆発、境界をまたぐピストン、液体の流入、エンティティによる変化、範囲外からの木の成長、ディスペンサー
- 見習いとモブによる畑・亀の卵の踏み荒らしは、範囲の真下なら高さを問わず防ぐ(地下の共同農場のため)。昇格後のプレイヤーは、min-y より下では制限しない(一定の信用が置けるため)

### 人間確認(盗まれたアカウント・ボットによるチャット荒らし対策)
- 対象: 初参加(`hasPlayedBefore()==false`)の人と、`pending_checks` に確認待ちの記録がある人。初参加の時点で記録を作り、合格で消す(途中で抜けても次のログインで再び確認)。`minarai.humancheck.bypass`(既定 OP)は対象外
- Java 版はチェストの画面(`ChestPrompt`)、統合版は Floodgate があればフォーム(`BedrockFormPrompt`。無ければチェストの画面)。指定された色のブロック(ボタン)を選ぶ。画面はログインから 4 秒後に開き、閉じると 2 秒後に開き直す
- 確認中はチャット・コマンド・移動(視点は可)・破壊・設置・操作・アイテムを捨てる・ダメージを止める。古い `AsyncPlayerChatEvent` は将来消されても動くよう型を直接参照せず、`Class.forName` で探して LOWEST で止める(`ChatGuard`。LunaChat などが受け取らないように)
- 間違いが `human-check.max-failures` 回、または `timeout-seconds` を過ぎたらキック(BAN しない)。キックは画面を閉じてから 0.5 秒後(すぐキックすると Java 版で理由が出ず「Connection Lost」になることがあった)
- チャットログを汚さないよう、チャットに出すのは合格後の見習いのようこそだけ。最初の案内・合格は画面中央のタイトル、不正解は画面のタイトル(統合版はフォームの本文)、制限・一時中断はアクションバー。タイトル・サブタイトルは画面の幅が狭い人でも見切れないよう短くする
- 確認中は見習いの案内を出さず、ようこそは合格の 1 秒後に出す
- ゲームの言語(`Player.locale()`)が `ja` 以外の人には `messages-en` の英語で出す(色名も英語)。管理コマンドとようこそは日本語のまま
- plugman reload では確認中の人の画面を閉じて中断し、読み込み後に最初からやり直す

### 案内表示
- 統合版のプレイヤーには、案内の `▶` を `»` に置き換えて送る(統合版のフォントに `▶` が無いため)。判定は Floodgate があれば Floodgate、無ければ Geyser-Spigot の API で行う(softdepend。どちらも無ければ Java 版として扱う)。状態は持たず、送るたびに確認する
- アクションバー: 制限にかかるたびに毎回
- 見習いがスポーンに `member-blocks`(看板)を置こうとしたときは、専用のメッセージ(`spawn-member-apprentice`)を出す。チャット案内は /minarai のみ(/shigen は出さない)。壊そうとしたときは通常のスポーンのメッセージ
- チャット案内(/shigen と /minarai のクリック可能な案内): ログイン中に初めて制限にかかったときの 1 回だけ
- ようこそメッセージ: 見習い期間中はログインのたびに表示する(初めて参加したかどうかは見ない。OP など見習いではない人には出さない)
- ネザーで制限にかかったときは、/shigen の代わりに /shigennether を案内する。ようこそメッセージでは /shigen・/shigennether・/okome・/minarai を、/minarai では /shigen・/shigennether を案内する
- 残り時間は /playtime に合わせて切り捨てる。1 分未満は「○秒」、0 以下(昇格の判定待ち)は「まもなく」。/minarai では「(放置時間は除く)」を赤の太字で表示する
- ようこそメッセージ: Java 版は「○時間」にホバーで「放置中は見習期間として計上されません」を表示する。統合版はホバーを表示できないため、`welcome-bedrock`(「※放置中は、見習期間の時間が進みません。」赤の太字)を改行して付け足す
- 警戒モード: 短時間に別々のブロックを壊そうとすると入り、チャット案内を 15 秒間隔で繰り返す。管理者通知は既定でオフ。**判定の仕組みは公開の告知に載せない**
- 表示を増やしすぎない。プレイヤーが何もしていないときは何も表示しない

### コマンド
- `/minarai`: 見習いの残り時間を表示
- `/shigen`: 資源ゲート前へ移動。全員使える(権限で縛らない。`minarai.shigen` を明示的に false にした場合のみ拒否)。移動後に資源ワールドのリセット案内を表示
- `/shigennether`: 資源ネザーゲート前へ移動。/shigen と同じ扱い(`minarai.shigennether`)。移動先 `resource-nether-gate` は任意設定で、未設定なら移動できない
- `/okome`: お米の迷宮型施設の前へ移動。/shigen と同じ扱い(`minarai.okome`)。移動先 `okome-gate` は任意設定。移動後は 3 行で、アイテムをエンダーチェストにしまうことと wiki の「白米の塔」のページを案内する(URL はページの URL をそのまま表示し、Java 版ではクリックで開く)。資源ワールドのリセット案内は出さない
- /shigen・/shigennether・/okome で別のワールドへ移動するときは、乗客(頭に乗せた MOB・人など)を降ろしてから移動する。同じワールド内では降ろさない(乗客ごと移動できる)
- `/minarai setgate`: 現在地と向きを /shigen の移動先として保存(管理者)
- `/minarai setgate nether`: 現在地と向きを /shigennether の移動先として保存(管理者)
- `/minarai setgate okome`: 現在地と向きを /okome の移動先として保存(管理者)
- `/minarai reload`: 設定の再読み込み(管理者)
- `/minarai humancheck approve <名前>` / `reset <名前>` / `status`: 人間確認を確認済みにする / 次のログインで確認させる / 確認中の人数と確認待ちの件数(管理者、コンソールでも可)
- `/minarai test on|off`: 自分を見習いとして扱う / 解除する(管理者、動作の確認用)。`test on` の時点のプレイ時間を placements.db の `testers` 表に保存し、そこから `apprentice.test-minutes` 分プレイすると、本物と同じくタイトルと効果音で昇格してテストを終える(再起動しても続く)。表示は本物の見習いとまったく同じにし、テスト中の旨は `test on` / `test off` の実行時だけ表示する。テスト中は `minarai.exempt` を持っていても見習いとして扱い、`minarai.bypass` を持っていてもスポーン保護を受ける(`ApprenticeService.bypassesSpawn`)。解除時は通常の判定に戻り、テスト中の設置記録は消える。1.5.0 で `test on` した人(時点が不明)は、最初の判定から数える

### 資源ワールドのリセット案内
- 毎月 1 日 5:20(Asia/Tokyo)にリセット
- 表示は /shigen・/shigennether の移動時だけ(資源ネザーも同じ日時)。「あと○日」、1 日未満は「あと○時間○分」。残り 3 日未満は赤の太字

## 過去にハマった点

- `config.getString(path, "")` のように既定値を渡すと、jar 内 config.yml の既定値が参照されない。既定値なしで取得して null を判定すること
- plugin.yml で `default: true` にした権限でも、登録されないと Bukkit は「OP のみ」として扱う。全員向けの機能を権限で縛らない
- IntelliJ の「アーティファクトのビルド」はクラスファイルが入らないことがある。必ず Gradle でビルドする
- `ResultSet.wasNull()` は直前に読んだ列を見る。null を判定したい列を読んだ直後に呼ぶ(ほかの列を先に読むと誤って判定される)
- config.yml の値に「: 」(コロン+スペース)を含めるときは、値全体を `"…"` で囲む。囲まないと YAML の区切りとして読まれ、jar の中の config.yml 全体が読めず、既定値がすべて使われなくなる
- Paper は乗客がいるプレイヤーを別のワールドへテレポートさせない(`CraftPlayer.teleport0` が false を返す。`PlayerTeleportEvent` より前の判定なのでイベントでは回避できない)。以前は乗り物から降りるだけで乗客を降ろさずに `teleportAsync` していたため、乗客がいる人の別ワールドへの /shigen が `-failed` になっていた。今は別のワールドのときだけ、先に `getChunkAtAsync` で移動先のチャンクを読み込み、メインスレッドの同じ tick で `eject()` → 同期の `teleport()` を行う。`teleportAsync` はチャンクの読み込み中に間が空き、その間にほかのプラグインが見た目の乗客を乗せ直す(1 秒ごとのタスクなど)とまた失敗するため

## ファイル構成(src/main/java/space/gorogoro/minaraiguard/)

- `MinaraiGuard.java`: メインクラス、初期化・リロード
- `GuardSettings.java`: config.yml の解析と検証
- `Zone.java`: スポーン範囲の判定
- `ApprenticeService.java`: 見習いの判定と昇格
- `PlacementStore.java`: 設置記録(SQLite、非同期)
- `WarningTracker.java`: 警戒モードの判定
- `Messenger.java`: メッセージ表示(MiniMessage)
- `BreakListener.java`: ブロック破壊の判定
- `SpawnListener.java`: スポーン保護
- `PlacementListener.java`: 設置記録の更新
- `SessionListener.java`: ログイン・ログアウト
- `MinaraiCommand.java` / `ShigenCommand.java`: コマンド(ShigenCommand は /shigen・/shigennether・/okome で共用)
- `Perms.java`: 権限ノード
- `BedrockSupport.java`: 統合版かどうかの判定(`FloodgateHook.java`・`GeyserHook.java` で各 API を呼ぶ)
- `PlayTimeHook.java`: PlayTimeRewards から放置を除いたプレイ時間を取得
- `HumanCheck.java`: 人間確認の進行(出題・判定・キック・plugman reload での中断)
- `CheckListener.java`: 確認中の操作の制限と、チェストの画面のクリック
- `ChestPrompt.java` / `BedrockFormPrompt.java`: Java 版のチェストの画面 / 統合版のフォーム
- `ChatGuard.java`: 古い `AsyncPlayerChatEvent` を型を参照せずに止める
