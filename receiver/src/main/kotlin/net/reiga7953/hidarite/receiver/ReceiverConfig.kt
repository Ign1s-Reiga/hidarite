package net.reiga7953.hidarite.receiver

import java.io.File
import java.security.SecureRandom
import java.util.Base64
import java.util.Properties

enum class ZoomMode { CTRL_WHEEL, KEYS }

enum class PanMode { NONE, WHEEL }

/**
 * 描画ソフトごとの「ジェスチャーをどのキーに変えるか」。
 * キー名は [KeyChord] の書式（JIS 配列の刻印に合わせている）。
 */
data class Profile(
    val zoomMode: ZoomMode = ZoomMode.CTRL_WHEEL,
    /** 指をこの倍率だけ広げるごとに 1 段ズームする。 */
    val zoomStepRatio: Double = 1.15,
    val zoomIn: String = "ctrl+;",
    val zoomOut: String = "ctrl+-",
    /** 指をこの角度だけ回すごとに 1 回回転キーを送る。ソフト側の 1 回あたりの回転角に合わせる。 */
    val rotateStepDeg: Double = 15.0,
    val rotateLeft: String = "-",
    val rotateRight: String = "^",
    val panMode: PanMode = PanMode.NONE,
    /** 指をこの距離だけ動かすごとにホイール 1 段分スクロールする。 */
    val panStepPx: Double = 40.0,
    val invertPan: Boolean = false,
)

data class ReceiverConfig(
    val port: Int,
    val token: String,
    val profile: Profile,
    /** 起動したら、接続用の QR コードのページをこの PC のブラウザで開く。 */
    val openQrOnStart: Boolean = true,
    /**
     * 入力を送るアプリ。前面のウィンドウの実行ファイル名に、このどれかが含まれるときだけ送る（大文字小文字は区別しない）。
     * 空ならどのアプリにも送る。
     */
    val targetApps: List<String> = DEFAULT_TARGET_APPS,
) {
    companion object {
        const val DEFAULT_PORT = 7953
        val DEFAULT_TARGET_APPS = listOf("clipstudiopaint", "ibispaint")
        private const val DEFAULT_FILE = "hidarite.properties"

        /**
         * `--config <path>` か、カレントディレクトリの hidarite.properties を読む。
         * トークンが無ければ作って書き戻す（iPad のホーム画面に追加した URL を使い続けられるように）。
         */
        fun load(args: Array<String>): ReceiverConfig {
            val path = args.indexOf("--config").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) } ?: DEFAULT_FILE
            val file = File(path)
            val props = Properties()
            if (file.isFile) file.reader(Charsets.UTF_8).use { props.load(it) }

            val token = props.getProperty("token")?.trim()?.takeIf { it.isNotEmpty() }
                ?: generateToken().also { saveToken(file, it) }

            val defaults = Profile()
            fun str(key: String, default: String) = props.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() } ?: default
            fun dbl(key: String, default: Double) = props.getProperty(key)?.trim()?.toDoubleOrNull() ?: default

            val profile = Profile(
                zoomMode = enumOrDefault(str("zoom.mode", ""), defaults.zoomMode),
                zoomStepRatio = dbl("zoom.stepRatio", defaults.zoomStepRatio).coerceAtLeast(1.01),
                zoomIn = str("zoom.in", defaults.zoomIn),
                zoomOut = str("zoom.out", defaults.zoomOut),
                rotateStepDeg = dbl("rotate.stepDeg", defaults.rotateStepDeg).coerceAtLeast(1.0),
                rotateLeft = str("rotate.left", defaults.rotateLeft),
                rotateRight = str("rotate.right", defaults.rotateRight),
                panMode = enumOrDefault(str("pan.mode", ""), defaults.panMode),
                panStepPx = dbl("pan.stepPx", defaults.panStepPx).coerceAtLeast(1.0),
                invertPan = str("pan.invert", "false").toBoolean(),
            )
            return ReceiverConfig(
                port = str("port", "").toIntOrNull() ?: DEFAULT_PORT,
                token = token,
                profile = profile,
                openQrOnStart = str("qr.open", "true").toBoolean(),
                // 空文字（target.apps=）なら全アプリに送る。キー自体が無ければ既定のアプリだけ
                targetApps = props.getProperty("target.apps")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
                    ?: DEFAULT_TARGET_APPS,
            )
        }

        private inline fun <reified E : Enum<E>> enumOrDefault(value: String, default: E): E =
            enumValues<E>().firstOrNull { it.name.equals(value, ignoreCase = true) } ?: default

        private fun generateToken(): String {
            val bytes = ByteArray(12)
            SecureRandom().nextBytes(bytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }

        private fun saveToken(file: File, token: String) {
            try {
                if (file.isFile) {
                    file.appendText("\ntoken=$token\n", Charsets.UTF_8)
                } else {
                    file.writeText(TEMPLATE.replace("{TOKEN}", token), Charsets.UTF_8)
                }
                log("接続用トークンを ${file.absolutePath} に保存しました")
            } catch (e: Exception) {
                log("トークンを保存できませんでした（今回だけ有効）: ${e.message}")
            }
        }

        private val TEMPLATE = """
            |# hidarite 受信アプリの設定
            |# iPad から接続するときに URL に付ける合言葉。漏れたら消して再起動すると作り直される
            |token={TOKEN}
            |port=$DEFAULT_PORT
            |
            |# 入力を送るアプリ（カンマ区切り）。前面のウィンドウの実行ファイル名にこのどれかが含まれるときだけ送る
            |# 別の画面の入力欄などに文字が入らないようにするため。空にするとどのアプリにも送る
            |target.apps=clipstudiopaint,ibispaint
            |
            |# 2 本指の拡大縮小: ctrl_wheel（Ctrl+ホイール）か keys（下の zoom.in / zoom.out を送る）
            |zoom.mode=ctrl_wheel
            |zoom.stepRatio=1.15
            |zoom.in=ctrl+;
            |zoom.out=ctrl+-
            |
            |# 2 本指の回転。描画ソフト側の回転ショートカットと 1 回あたりの角度に合わせる（既定値は要確認）
            |rotate.stepDeg=15
            |rotate.left=-
            |rotate.right=^
            |
            |# 2 本指の移動: none か wheel
            |pan.mode=none
            |pan.stepPx=40
            |pan.invert=false
            |
            |# 起動したら、接続用の QR コードのページ（http://localhost:ポート/qr）をこの PC のブラウザで開く
            |qr.open=true
            |""".trimMargin()
    }
}
