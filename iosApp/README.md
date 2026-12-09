# iosApp（下書き）

ここにある Swift ファイルは **まだ Xcode でビルドしていない下書き** です。
Mac で Xcode のプロジェクトを作ってから、このフォルダのファイルを追加してください。

## 構成

| ファイル | 役割 |
|---|---|
| `HidariteApp.swift` | エントリポイント |
| `ContentView.swift` | 画面全体。ボタン群とタッチ面を Liquid Glass（`glassEffect`）で並べる |
| `TouchSurface.swift` | UIKit で生のタッチ点を受け、Kotlin の `Controller` に渡す |
| `Connection.swift` | 受信アプリへの WebSocket（`URLSessionWebSocketTask`） |

ジェスチャー判定・ボタン配置・プロトコルは `shared` モジュール（Kotlin）にあり、Web 版と同じものを使います。

## Xcode プロジェクトの作り方

1. Xcode で「iOS → App」を新規作成する。保存先はこの `iosApp/`、名前は `HidariteApp`、Interface は SwiftUI。
2. 自動で作られた `ContentView.swift` と `HidariteAppApp.swift` を消し、このフォルダの 4 ファイルをプロジェクトに追加する。
3. Kotlin の framework をビルドする Run Script を足す（Build Phases の一番上、「Compile Sources」より前）:

   ```sh
   cd "$SRCROOT/.."
   ./gradlew :shared:embedAndSignAppleFrameworkForXcode
   ```

4. Build Settings を設定する:
   - `ENABLE_USER_SCRIPT_SANDBOXING` = `NO`（上の Run Script が Gradle を動かせるように）
   - Framework Search Paths に `$(SRCROOT)/../shared/build/xcode-frameworks/$(CONFIGURATION)/$(SDK_NAME)`
   - Other Linker Flags に `-framework HidariteShared`
   - iOS Deployment Target は 26.0（`glassEffect` を使うため）
5. Info.plist に追加する:
   - `NSLocalNetworkUsageDescription` … 「同じネットワークの PC に操作を送るために使います」など
   - `NSAppTransportSecurity` → `NSAllowsLocalNetworking` = `YES`（LAN 内の `ws://` を許可する）

## サイドロード

Mac が手元にあれば、Xcode から実機に直接入れるのが一番簡単です（無料の Apple ID だと 7 日で期限切れ）。
