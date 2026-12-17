package net.reiga7953.hidarite.receiver

import java.io.File
import java.security.SecureRandom
import java.util.Base64
import java.util.Properties

enum class ZoomMode {
    /** Ctrl を押しながらホイール。 */
    CTRL_WHEEL,

    /** ホイールだけ。 */
    WHEEL,

    /** zoomIn / zoomOut のキーを送る。 */
    KEYS,
}

enum class RotateMode {
    /** rotateLeft / rotateRight のキーを送る。 */
    KEYS,

    /** Shift を押しながらホイール。 */
    SHIFT_WHEEL,
}

enum class PanMode {
    NONE,

    /** ホイールでスクロールする。 */
    WHEEL,

    /** 手のひらツールのキー（panKey）を押したまま、マウスの左ボタンでドラッグする。 */
    HAND_DRAG,
}

/**
 * 描画ソフトごとの「ジェスチャーをどの入力に変えるか」。
 * キー名は [KeyChord] の書式（JIS 配列の刻印に合わせている）。
 */
data class Profile(
    val zoomMode: ZoomMode = ZoomMode.CTRL_WHEEL,
    /** 指をこの倍率だけ広げるごとに 1 段ズームする。 */
    val zoomStepRatio: Double = 1.15,
    val zoomIn: String = "ctrl+;",
    val zoomOut: String = "ctrl+-",
    val rotateMode: RotateMode = RotateMode.KEYS,
    val rotateLeft: String = "-",
    /** JIS 配列の「^」キー。US 配列の「'」と同じキーで、クリスタの既定の右回転。 */
    val rotateRight: String = "^",
    /** shift_wheel のとき、回転の向きを逆にする。 */
    val invertRotate: Boolean = false,
    val panMode: PanMode = PanMode.HAND_DRAG,
    /** hand_drag のとき押しておく、手のひらツールに切り替えるキー。 */
    val panKey: String = "space",
    /** wheel のとき、この距離（ピクセル）だけ動かすごとにホイール 1 段分スクロールする。 */
    val panStepPx: Double = 40.0,
    val invertPan: Boolean = false,
) {
    companion object {
        /** アプリごとの組み込みの既定値。app は [ReceiverConfig.targetApps] の要素。 */
        fun builtIn(app: String?): Profile = when (app) {
            // ibisPaint の Windows 版: ホイールで拡大縮小、Shift+ホイールで回転
            "ibispaint" -> Profile(zoomMode = ZoomMode.WHEEL, rotateMode = RotateMode.SHIFT_WHEEL)
            // クリスタ: Ctrl+ホイールで拡大縮小、「-」「^」（US 配列の「'」）で 15 度ずつ回転
            else -> Profile()
        }

        /**
         * properties から、prefix（例: "ibispaint."）付きのキーで上書きしたプロファイルを作る。
         * 書かれていない項目は defaults のまま。
         */
        internal fun from(props: Properties, prefix: String, defaults: Profile): Profile {
            fun raw(key: String) = props.getProperty(prefix + key)?.trim()?.takeIf { it.isNotEmpty() }
            fun str(key: String, default: String) = raw(key) ?: default
            fun dbl(key: String, default: Double) = raw(key)?.toDoubleOrNull() ?: default
            fun bool(key: String, default: Boolean) = raw(key)?.toBooleanStrictOrNull() ?: default
            return Profile(
                zoomMode = enumOrDefault(raw("zoom.mode"), defaults.zoomMode),
                zoomStepRatio = dbl("zoom.stepRatio", defaults.zoomStepRatio).coerceAtLeast(1.01),
                zoomIn = str("zoom.in", defaults.zoomIn),
                zoomOut = str("zoom.out", defaults.zoomOut),
                rotateMode = enumOrDefault(raw("rotate.mode"), defaults.rotateMode),
                rotateLeft = str("rotate.left", defaults.rotateLeft),
                rotateRight = str("rotate.right", defaults.rotateRight),
                invertRotate = bool("rotate.invert", defaults.invertRotate),
                panMode = enumOrDefault(raw("pan.mode"), defaults.panMode),
                panKey = str("pan.key", defaults.panKey),
                panStepPx = dbl("pan.stepPx", defaults.panStepPx).coerceAtLeast(1.0),
                invertPan = bool("pan.invert", defaults.invertPan),
            )
        }

        private inline fun <reified E : Enum<E>> enumOrDefault(value: String?, default: E): E =
            enumValues<E>().firstOrNull { it.name.equals(value, ignoreCase = true) } ?: default
    }
}

data class ReceiverConfig(
    val port: Int,
    val token: String,
    /** targetApps の要素ごとのプロファイル。 */
    val profiles: Map<String, Profile> = emptyMap(),
    /** どの targetApps にも当てはまらないとき（targetApps が空のときなど）のプロファイル。 */
    val fallbackProfile: Profile = Profile(),
    /** 起動したら、接続用の QR コードのページをこの PC のブラウザで開く。 */
    val openQrOnStart: Boolean = true,
    /**
     * 入力を送るアプリ。前面のウィンドウの実行ファイル名に、このどれかが含まれるときだけ送る（大文字小文字は区別しない）。
     * 空ならどのアプリにも送る。
     */
    val targetApps: List<String> = DEFAULT_TARGET_APPS,
    /** ボタンなどの割り当て（レイアウトのプロファイル）を保存するファイル。設定ファイルと同じフォルダに置く。 */
    val layoutProfilesFile: File = File(DEFAULT_LAYOUT_PROFILES_FILE),
    /** クリスタ（コンパニオンモード）につなぎ直すための情報を保存するファイル。設定ファイルと同じフォルダに置く。 */
    val companionSessionFile: File = File(DEFAULT_COMPANION_SESSION_FILE),
) {
    /** app は [targetApps] の要素（前面のアプリに合ったもの）。 */
    fun profileFor(app: String?): Profile = app?.let { profiles[it] } ?: fallbackProfile

    companion object {
        const val DEFAULT_PORT = 7953
        val DEFAULT_TARGET_APPS = listOf("clipstudiopaint", "ibispaint")
        private const val DEFAULT_FILE = "hidarite.properties"
        private const val DEFAULT_LAYOUT_PROFILES_FILE = "hidarite-profiles.json"
        private const val DEFAULT_COMPANION_SESSION_FILE = "hidarite-csp.json"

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
            val folder = file.absoluteFile.parentFile
            return fromProperties(props, token).copy(
                layoutProfilesFile = File(folder, DEFAULT_LAYOUT_PROFILES_FILE),
                companionSessionFile = File(folder, DEFAULT_COMPANION_SESSION_FILE),
            )
        }

        internal fun fromProperties(props: Properties, token: String): ReceiverConfig {
            fun str(key: String, default: String) = props.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() } ?: default

            // 空文字（target.apps=）なら全アプリに送る。キー自体が無ければ既定のアプリだけ
            val targetApps = props.getProperty("target.apps")
                ?.split(',')?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }
                ?: DEFAULT_TARGET_APPS

            return ReceiverConfig(
                port = str("port", "").toIntOrNull() ?: DEFAULT_PORT,
                token = token,
                // アプリごとの設定は「アプリ名.」を頭に付ける（例: ibispaint.rotate.mode）
                profiles = targetApps.associateWith { app -> Profile.from(props, "$app.", Profile.builtIn(app)) },
                // 頭に何も付けない設定は、どのアプリにも当てはまらないときに使う
                fallbackProfile = Profile.from(props, "", Profile()),
                openQrOnStart = str("qr.open", "true").toBoolean(),
                targetApps = targetApps,
            )
        }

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
            |# ジェスチャーの送り方はアプリごとに決める。「アプリ名.」を頭に付けて書く（書かなければ組み込みの既定値）
            |#
            |# 2 本指の拡大縮小 zoom.mode: ctrl_wheel（Ctrl+ホイール）/ wheel（ホイールだけ）/ keys（zoom.in と zoom.out を送る）
            |# 2 本指の回転 rotate.mode: keys（rotate.left と rotate.right を送る）/ shift_wheel（Shift+ホイール）
            |#   指を何度回すごとに 1 回回転させるかは、iPad 側の設定画面で決める
            |# 2 本指の移動 pan.mode: hand_drag（pan.key を押しながらドラッグ）/ wheel（ホイールでスクロール）/ none
            |#
            |# クリスタ（既定値と同じ）
            |#clipstudiopaint.zoom.mode=ctrl_wheel
            |#clipstudiopaint.rotate.mode=keys
            |#clipstudiopaint.rotate.left=-
            |#clipstudiopaint.rotate.right=^
            |#
            |# ibisPaint（既定値と同じ）
            |#ibispaint.zoom.mode=wheel
            |#ibispaint.rotate.mode=shift_wheel
            |#ibispaint.rotate.invert=false
            |
            |# 起動したら、接続用の QR コードのページ（http://localhost:ポート/qr）をこの PC のブラウザで開く
            |qr.open=true
            |""".trimMargin()
    }
}
