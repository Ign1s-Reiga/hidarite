package net.reiga7953.hidarite.protocol

/**
 * iPad → PC に流すメッセージ。
 *
 * 1 メッセージ = 1 行のテキストで、空白区切り。依存ライブラリを増やさないために手書きしている。
 *
 * ```
 * hello 3
 * key tap ctrl+z
 * key down space
 * zoom 1.0234
 * rot cw
 * pan 3.0 -1.5
 * pan end
 * release
 * ```
 */
/**
 * 2: 回転を「角度」ではなく「1 回分」で送るようにした（何度ごとに 1 回にするかはクライアント側で決める）。
 * 3: 移動を PC の画面のピクセル単位（クライアント側で速さを掛けたあと）にし、終わりを「pan end」で知らせるようにした。
 */
const val PROTOCOL_VERSION: Int = 3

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

    /** 押しっぱなしのキーを全部離す。切断時や画面を離れたときに送る。 */
    data object ReleaseAll : Message

    fun encode(): String = when (this) {
        is Hello -> "hello $version"
        is Key -> "key ${action.wire} $chord"
        is Zoom -> "zoom $factor"
        is RotateStep -> if (clockwise) "rot cw" else "rot ccw"
        is Pan -> "pan $dx $dy"
        PanEnd -> "pan end"
        ReleaseAll -> "release"
    }

    companion object {
        /** 解釈できない行は null を返す。 */
        fun decode(line: String): Message? {
            val parts = line.trim().split(' ').filter { it.isNotEmpty() }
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
                "release" -> ReleaseAll
                else -> null
            }
        }
    }
}
