package net.reiga7953.hidarite.protocol

/**
 * iPad → PC に流すメッセージ。
 *
 * 1 メッセージ = 1 行のテキストで、空白区切り。依存ライブラリを増やさないために手書きしている。
 *
 * ```
 * hello 1
 * key tap ctrl+z
 * key down space
 * zoom 1.0234
 * rot -2.5
 * pan 3.0 -1.5
 * release
 * ```
 */
const val PROTOCOL_VERSION: Int = 1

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

    /** 前回からの回転量（度）。正なら時計回り。 */
    data class Rotate(val degrees: Double) : Message

    /** 前回からの移動量（iPad 側のポイント単位）。 */
    data class Pan(val dx: Double, val dy: Double) : Message

    /** 押しっぱなしのキーを全部離す。切断時や画面を離れたときに送る。 */
    data object ReleaseAll : Message

    fun encode(): String = when (this) {
        is Hello -> "hello $version"
        is Key -> "key ${action.wire} $chord"
        is Zoom -> "zoom $factor"
        is Rotate -> "rot $degrees"
        is Pan -> "pan $dx $dy"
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
                "rot" -> parts.getOrNull(1)?.toDoubleOrNull()?.let { Rotate(it) }
                "pan" -> {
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
