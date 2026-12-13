# iosApp（iPad アプリ）

SwiftUI 版の iPad アプリです。画面は SwiftUI（Liquid Glass）で作り、ジェスチャー判定・ボタン配置・プロトコルは
`shared` モジュール（Kotlin）を静的 framework（`HidariteShared`）にして Web 版と同じものを使います。

## 構成

| ファイル | 役割 |
|---|---|
| `project.yml` | XcodeGen の設定。ここから `HidariteApp.xcodeproj` を作る（`.xcodeproj` はリポジトリに入れない） |
| `HidariteApp/HidariteApp.swift` | エントリポイント |
| `HidariteApp/ContentView.swift` | 画面全体。ボタン群・つまみ・帯・タッチ面を Liquid Glass（`glassEffect`）で並べる |
| `HidariteApp/TouchSurface.swift` | UIKit で生のタッチ点を受け、Kotlin の `Controller` に渡す |
| `HidariteApp/Connection.swift` | 受信アプリへの WebSocket（`URLSessionWebSocketTask`） |
| `HidariteApp/QRScannerView.swift` | 受信アプリの QR コードをカメラで読み取る画面（VisionKit の `DataScannerViewController`） |
| `HidariteApp/Assets.xcassets` | アプリのアイコン（`web/src/jsMain/resources/icon.svg` から書き出したもの） |

## ビルド（GitHub Actions）

Mac がなくてもビルドできるように、GitHub Actions の macOS 26（Xcode 26）でビルドしています（`.github/workflows/build.yml`）。

- `v*` のタグを push すると、署名なしの ipa（`hidarite-vX.Y.Z-ios-unsigned.ipa`）が [Releases](https://github.com/Ign1s-Reiga/hidarite/releases) に公開されます。ふだんはこれを使ってください。
- `main` への push のたびにもビルドされ、実行結果のページの Artifacts に `hidarite-ios-unsigned` として残ります（最新の変更を試したいとき向け）。

## iPad に入れる（Windows から）

署名なしの ipa はそのままでは入らないので、Apple ID で署名して入れます。

1. Windows に [Sideloadly](https://sideloadly.io/) を入れ、iPad を USB でつなぐ。
2. Sideloadly に ipa を入れ、Apple ID を指定してインストールする。
3. iPad で「設定」→「一般」→「VPN とデバイス管理」から、自分の Apple ID の開発元を信頼する。
4. 初めてのときは「設定」→「プライバシーとセキュリティ」→「デベロッパモード」をオンにする（再起動が要る）。

無料の Apple ID で署名したアプリは 7 日で開けなくなるので、そのたびに入れ直してください。

## 使い方

1. 受信アプリを起動すると、PC のブラウザに接続用の QR コードが出る。
2. iPad アプリの「設定」→「QR コードで接続」を押して、その QR コードを写す（初めて起動したときは自動で読み取り画面が開く）。
   Web 版と同じ QR コードで、読み取ると IP アドレス・ポート・トークンが入ってそのまま接続する。
3. 初めてのときは、カメラと「ローカルネットワーク上のデバイスの検出と接続」の許可を聞かれるので、許可する。

QR コードを使わずに、「設定」の「接続」に IP アドレス・ポート・トークン（URL の `t=` のあとの文字列）を手で入れて「この内容で接続」を押しても同じです。

## Mac でビルドする場合

```sh
./gradlew :shared:linkReleaseFrameworkIosArm64
brew install xcodegen
cd iosApp && xcodegen generate && open HidariteApp.xcodeproj
```

Xcode で Signing の Team を自分の Apple ID にすれば、そのまま iPad に入れられます。
`shared` を変えたときは、最初の Gradle のコマンドをもう一度実行してください。
