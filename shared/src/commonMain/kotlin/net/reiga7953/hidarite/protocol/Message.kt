package net.reiga7953.hidarite.protocol

import net.reiga7953.hidarite.layout.AdjustTarget

/**
 * iPad → PC に流すメッセージ。
 *
 * 1 メッセージ = 1 行のテキストで、空白区切り。依存ライブラリを増やさないために手書きしている。
 *
 * ```
 * hello 5
 * key tap ctrl+z
 * key down space
 * zoom 1.0234
 * rot cw
 * pan 3.0 -1.5
 * pan end
 * touch 1.02 -0.5 3.0 -1.5
 * touch end
 * adjust size 1 ]
 * adjust opacity -1
 * quick ctrl+d 選択を解除
 * quick none ペン
 * profile select クリスタ
 * profile auto
 * csp pair https://companion.clip-studio.com/rc/ja-jp?s=...
 * release
 * ```
 *
 * PC → iPad のメッセージは [ServerMessage] を参照。
 */
/**
 * 2: 回転を「角度」ではなく「1 回分」で送るようにした（何度ごとに 1 回にするかはクライアント側で決める）。
 * 3: 移動を PC の画面のピクセル単位（クライアント側で速さを掛けたあと）にし、終わりを「pan end」で知らせるようにした。
 * 4: 2 本指の操作をそのまま疑似タッチとして送る「touch」を足した。
 * 5: プロファイルを足した。PC から「profiles」で今の割り当てを送り、iPad は「profile」で手動で切り替える。
 * 6: クリスタのコンパニオンモードを足した。iPad で読んだクリスタの QR コードの URL を「csp pair」で送り、PC は「csp」でつながり方を返す。
 *    つまみで値を直接変える「adjust」と、クイックアクセスの項目を実行する「quick」を足した。
 */
const val PROTOCOL_VERSION: Int = 6

enum class KeyAction(val wire: String) {
    DOWN("down"),
    UP("up"),
    TAP("tap"),
    ;

    companion object {
        fun fromWire(value: String): KeyAction? = entries.firstOrNull { it.wire == value }
    }
}

sealed interface Message {
    /** 接続直後に送る。 */
    data class Hello(val version: Int) : Message

    /** キーの組み合わせ（例: `ctrl+shift+z`）。空白は含められない。 */
    data class Key(val chord: String, val action: KeyAction) : Message

    /** 前回からの拡大率。1.0 より大きければ拡大。 */
    data class Zoom(val factor: Double) : Message

    /** キャンバスを 1 回分回す。1 回が何度の指の動きに当たるかはクライアントの設定で決まる。 */
    data class RotateStep(val clockwise: Boolean) : Message

    /** 前回からの移動量。PC の画面のピクセル単位（iPad 側で速さを掛けたもの）。 */
    data class Pan(val dx: Double, val dy: Double) : Message

    /** 2 本指の移動が終わった。 */
    data object PanEnd : Message

    /**
     * 2 本指の操作を疑似タッチとして送る。値はすべて前回からの差分。
     * scale は拡大率（1 で変化なし）、rotationDeg は時計回りが正、dx・dy は PC の画面のピクセル単位（速さを掛けたもの）。
     */
    data class Touch(val scale: Double, val rotationDeg: Double, val dx: Double, val dy: Double) : Message

    /** 疑似タッチの指を離す。 */
    data object TouchEnd : Message

    /**
     * つまみ 1 回分（steps は時計回りが正）。クリスタにつないでいれば値を直接変え、そうでなければ fallback のキーを steps の回数だけ送る。
     * fallback が空なら何も送らない。
     */
    data class Adjust(val target: AdjustTarget, val steps: Int, val fallback: String = "") : Message

    /**
     * クリスタのクイックアクセスの項目（名前で指す。空白も入れられる）を実行する。クリスタに頼めなければ fallback のキーを送る（空なら何もしない）。
     */
    data class QuickAccess(val name: String, val fallback: String = "") : Message

    /** 押しっぱなしのキーを全部離す。切断時や画面を離れたときに送る。 */
    data object ReleaseAll : Message

    /** プロファイルを手で選ぶ。name が null なら、前面のアプリに合わせた自動の切り替えに戻す。名前には空白も入れられる。 */
    data class SelectProfile(val name: String?) : Message

    /** クリスタの「スマートフォンと接続」の QR コードの URL（[CompanionLink]）。PC がこれでクリスタにつなぐ。空白は含められない。 */
    data class PairCompanion(val url: String) : Message

    fun encode(): String = when (this) {
        is Hello -> "hello $version"
        is Key -> "key ${action.wire} $chord"
        is Zoom -> "zoom $factor"
        is RotateStep -> if (clockwise) "rot cw" else "rot ccw"
        is Pan -> "pan $dx $dy"
        PanEnd -> "pan end"
        is Touch -> "touch $scale $rotationDeg $dx $dy"
        TouchEnd -> "touch end"
        is Adjust -> "adjust ${target.wire} $steps" + if (fallback.isEmpty()) "" else " $fallback"
        is QuickAccess -> "quick ${fallback.ifEmpty { NO_KEY }} $name"
        ReleaseAll -> "release"
        is SelectProfile -> if (name == null) "profile auto" else "profile select $name"
        is PairCompanion -> "csp pair $url"
    }

    companion object {
        /** 代わりのキーが無いことを表す語（キーの名前としては読めないもの）。 */
        private const val NO_KEY = "none"

        /** 解釈できない行は null を返す。 */
        fun decode(line: String): Message? {
            // プロファイルの名前は空白を含められるので、空白で分ける前に読む
            val trimmed = line.trim()
            if (trimmed == "profile auto") return SelectProfile(null)
            if (trimmed.startsWith("profile select ")) {
                return trimmed.removePrefix("profile select ").trim().takeIf { it.isNotEmpty() }?.let { SelectProfile(it) }
            }
            if (trimmed.startsWith("quick ")) {
                val rest = trimmed.removePrefix("quick ")
                val key = rest.substringBefore(' ')
                val name = rest.substringAfter(' ', "").trim()
                if (key.isEmpty() || name.isEmpty()) return null
                return QuickAccess(name, if (key == NO_KEY) "" else key)
            }
            val parts = trimmed.split(' ').filter { it.isNotEmpty() }
            if (parts.isEmpty()) return null
            return when (parts[0]) {
                "hello" -> parts.getOrNull(1)?.toIntOrNull()?.let { Hello(it) }
                "key" -> {
                    if (parts.size != 3) return null
                    val action = KeyAction.fromWire(parts[1]) ?: return null
                    Key(parts[2], action)
                }
                "zoom" -> parts.getOrNull(1)?.toDoubleOrNull()?.takeIf { it > 0.0 }?.let { Zoom(it) }
                "rot" -> when (parts.getOrNull(1)) {
                    "cw" -> RotateStep(clockwise = true)
                    "ccw" -> RotateStep(clockwise = false)
                    else -> null
                }
                "pan" -> {
                    if (parts.getOrNull(1) == "end") return if (parts.size == 2) PanEnd else null
                    val dx = parts.getOrNull(1)?.toDoubleOrNull() ?: return null
                    val dy = parts.getOrNull(2)?.toDoubleOrNull() ?: return null
                    Pan(dx, dy)
                }
                "touch" -> {
                    if (parts.getOrNull(1) == "end") return if (parts.size == 2) TouchEnd else null
                    if (parts.size != 5) return null
                    val scale = parts[1].toDoubleOrNull()?.takeIf { it > 0.0 } ?: return null
                    val rotation = parts[2].toDoubleOrNull() ?: return null
                    val dx = parts[3].toDoubleOrNull() ?: return null
                    val dy = parts[4].toDoubleOrNull() ?: return null
                    Touch(scale, rotation, dx, dy)
                }
                "adjust" -> {
                    if (parts.size !in 3..4) return null
                    val target = AdjustTarget.fromWire(parts[1]) ?: return null
                    val steps = parts[2].toIntOrNull()?.takeIf { it != 0 } ?: return null
                    Adjust(target, steps, parts.getOrNull(3) ?: "")
                }
                "release" -> ReleaseAll
                "csp" -> if (parts.size == 3 && parts[1] == "pair") PairCompanion(parts[2]) else null
                else -> null
            }
        }
    }
}
