# hidarite

iPad を、液タブ用の左手デバイスにするためのアプリです。

- iPad 上の 2 本指の拡大縮小・回転、2 本指タップ・3 本指タップ、ボタンを PC に送る
- PC 側の受信アプリが、それをキー入力・ホイール入力に変えて描画ソフトに流す

```
iPad（Safari の Web 版 / 将来は SwiftUI アプリ）
   │  WebSocket（同じ Wi-Fi 内、URL のトークンで認証）
   ▼
Windows の受信アプリ（receiver）── SendInput ──▶ 描画ソフト
```

## 構成

| モジュール | 中身 | 動く場所 |
|---|---|---|
| `shared` | プロトコル、ジェスチャー判定、ボタン配置、`Controller`（Kotlin Multiplatform） | どこでも |
| `web` | Web 版の試作（Kotlin/JS）。受信アプリが配信する | iPad の Safari |
| `receiver` | 受信アプリ（Kotlin/JVM + Ktor + JNA）。Web 版を jar に同梱 | Windows |
| `iosApp` | SwiftUI 版の下書き（Liquid Glass）。Mac の Xcode でビルドする | iPad |

> **注意:** このコードはまだ一度もビルドしていません（作成した環境から Maven Central に届かなかったため）。
> 最初のビルドで依存バージョンやコンパイルエラーの修正が要るかもしれません。

## 必要なもの

- WSL2 側: JDK 24 以上（Gradle を動かす用）
- Windows 側: JDK 24 以上（受信アプリを動かす用）
- iPad と PC が同じネットワークにいること

## 使い方

### 1. テストを回す（WSL2）

```sh
./gradlew :shared:jvmTest :receiver:test
```

ジェスチャー判定などの共通ロジックは JVM 上でテストしています（JS でのテストは Node.js と npm パッケージが要るので回していません）。

### Web 版について

Web 版は npm パッケージを使っていないので、webpack を通さずに Kotlin/JS の出力（1 ファイル）をそのまま配信しています。
そのため Node.js も Yarn / npm / pnpm も要りません。`./gradlew :web:webBundle` で `web/build/webBundle` にまとまります。

`./gradlew build` や `:web:jsBrowserDistribution` を実行すると、Kotlin の Gradle プラグイン標準の webpack が走り、Node.js と Yarn をダウンロードしにいくので注意してください。

### 2. 受信アプリを作る（WSL2）

```sh
./gradlew :receiver:fatJar
```

`receiver/build/libs/receiver-all.jar` ができます。Web 版もこの中に入っています。

### 3. 受信アプリを起動する（Windows）

jar を Windows 側の好きなフォルダにコピーして、PowerShell で:

```powershell
java -jar receiver-all.jar
```

- 初回はそのフォルダに `hidarite.properties` が作られ、接続用のトークンが保存されます。
- Windows ファイアウォールの確認が出たら「プライベート ネットワーク」を許可してください。
- 描画ソフトを管理者権限で動かしている場合は、受信アプリも管理者で起動しないとキーが届きません。

起動すると、iPad で開く URL が表示されます:

```
  http://192.168.0.10:7953/?t=xxxxxxxxxxxxxxxx    [Wi-Fi]
```

### 4. iPad で開く

受信アプリを起動すると、PC のブラウザに接続用の QR コードのページ（`http://localhost:7953/qr`）が開きます。
iPad のカメラで読み取ると、そのまま Safari で開けます。共有メニューの「ホーム画面に追加」をすると、次からは全画面で使えます。

- ネットワークが複数あるときは、つながりそうな順（家の LAN のアドレスが先、WSL や Hyper-V の仮想アダプタが後ろ）に QR コードが並びます。
- QR コードのページは URL にトークンが入るので、受信アプリを動かしている PC からしか開けません。
- 自動でブラウザを開かないようにするには、`hidarite.properties` に `qr.open=false` を書きます。
- QR コードを使わずに、コンソールに出る URL を Safari で直接開いても同じです。

### WSL2 の中で動かして試す

```sh
./gradlew :receiver:run
```

Windows 以外ではキー入力を送らず、ログに出すだけになります。
WSL2 は既定では NAT なので iPad からは届きませんが、Windows のブラウザで `http://localhost:7953/?t=...` を開けば試せます
（マウスでは 2 本指操作ができないので、ボタンとつまみの確認向け）。

## 操作（既定）

| 操作 | クリスタ | ibisPaint |
|---|---|---|
| 2 本指で広げる・つまむ | Ctrl+ホイール | ホイール |
| 2 本指で回す | `-`（左回転）/ `^`（右回転、US 配列の `'`） | Shift+ホイール |
| 2 本指でスライド | Space（手のひらツール）を押しながら左ドラッグ | 同じ |
| 2 本指タップ | Ctrl+Z | Ctrl+Z |
| 3 本指タップ | Ctrl+Y | Ctrl+Y |
| つまみを回す | `]`（時計回り）/ `[`（反時計回り）。ブラシサイズ | 同じ |
| ボタン | `shared/.../layout/Layout.kt` の `Layouts.standard` | 同じ |

回転は、指を一定の角度（既定は 15 度）回すごとに 1 回分を送ります。この角度は受信アプリではなく iPad 側（共有モジュールの `ClientSettings`）で決めています。
Web 版では右上の「設定」から変えられ、値は iPad の Safari（localStorage）に保存されます。

2 本指の操作は、動き始めの向きで「移動だけ」か「拡大縮小と回転」のどちらかに決まります（移動中に Ctrl+ホイールなどが混ざらないようにするため）。
移動は、指を動かした距離に速さ（既定は 1.5 倍、`ClientSettings.panSpeed`）を掛けた分だけマウスでドラッグします。速さも Web 版の「設定」から変えられます。
ドラッグ中はマウスカーソルが動き、指を離すと元の位置に戻ります。ペンを画面に近づけているとカーソルの取り合いになるので、移動するときはペンを少し離してください。

2 本指のジェスチャーの送り方は、前面にあるアプリに合わせて自動で切り替わります。
変えたいときは `hidarite.properties` に「アプリ名.」を頭に付けて書きます（例: `ibispaint.rotate.invert=true` で ibisPaint の回転の向きを逆にする）。
書ける項目は、初回起動時に作られる `hidarite.properties` のコメントにまとめてあります。
頭に何も付けない設定（`zoom.mode` など）は、`target.apps` のどれにも当てはまらないときだけ使います。

### 入力を送るアプリ

受信アプリは、届く先のウィンドウが描画ソフトのときだけ入力を送ります。
キーは前面のウィンドウ、ホイールはマウスカーソルの下のウィンドウに届くので、それぞれの実行ファイル名を確かめています。
別の画面で開いているチャット欄などに文字が入ってしまうのを防ぐためです。

対象は `hidarite.properties` の `target.apps` で決めます（実行ファイル名の一部、カンマ区切り、大文字小文字は区別しない）。
既定は `clipstudiopaint,ibispaint` です。`target.apps=` と空にすると、どのアプリにも送ります。

### キーの書き方

`ctrl+shift+z` のように `+` でつなぎます。修飾キーは `ctrl` `shift` `alt` `win`。
記号は **JIS 配列の刻印** で書きます（`^` `-` `@` `[` `]` `;` `:` `,` `.` `/` `yen` `_`）。
名前で書けないキーは `vk:0xDE` のように仮想キーコードで書けます。

## これからやること

- [ ] 実機で操作感を詰める（遊びの量、ズームの段の細かさ）
- [ ] `InjectSyntheticPointerInput` でタッチを合成する入力方式を足す（描画ソフト側のピンチ・回転をそのまま使う）
- [ ] ボタン配置を iPad 側で編集・保存できるようにする
- [ ] 描画ソフトごとのプロファイル切り替え
- [ ] SwiftUI 版（`iosApp`）を Mac でビルドする
