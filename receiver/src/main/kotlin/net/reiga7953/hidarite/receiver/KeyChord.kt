package net.reiga7953.hidarite.receiver

/**
 * `ctrl+shift+z` のような文字列を Windows の仮想キーコードの並びにしたもの。
 * 修飾キーが先、主キーが最後。押すときは前から、離すときは後ろから。
 *
 * 記号のキー名は JIS 配列の刻印に合わせている（例: `^` は「へ」のキー、`;` は「れ」のキー）。
 * 名前で書けないキーは `vk:0xDE` のようにコードを直接書ける。
 */
data class KeyChord(val keys: List<Int>) {
    companion object {
        const val VK_SHIFT = 0x10
        const val VK_CONTROL = 0x11
        const val VK_MENU = 0x12

        private val NAMED: Map<String, Int> = mapOf(
            "ctrl" to VK_CONTROL,
            "control" to VK_CONTROL,
            "shift" to VK_SHIFT,
            "alt" to VK_MENU,
            "win" to 0x5B,
            "space" to 0x20,
            "enter" to 0x0D,
            "tab" to 0x09,
            "esc" to 0x1B,
            "escape" to 0x1B,
            "backspace" to 0x08,
            "delete" to 0x2E,
            "del" to 0x2E,
            "insert" to 0x2D,
            "home" to 0x24,
            "end" to 0x23,
            "pageup" to 0x21,
            "pagedown" to 0x22,
            "left" to 0x25,
            "up" to 0x26,
            "right" to 0x27,
            "down" to 0x28,
            // JIS 配列の記号キー
            "-" to 0xBD,
            "^" to 0xDE,
            "\\" to 0xDC,
            "yen" to 0xDC,
            "@" to 0xC0,
            "[" to 0xDB,
            ";" to 0xBB,
            ":" to 0xBA,
            "]" to 0xDD,
            "," to 0xBC,
            "." to 0xBE,
            "/" to 0xBF,
            "_" to 0xE2,
        )

        /** SendInput で KEYEVENTF_EXTENDEDKEY を付ける必要があるキー。 */
        val EXTENDED: Set<Int> = setOf(0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, 0x2D, 0x2E, 0x5B)

        private val FUNCTION_KEY = Regex("f([1-9]|1[0-9]|2[0-4])")

        fun parse(text: String): KeyChord? {
            val parts = text.trim().lowercase().split('+')
            if (parts.isEmpty() || parts.any { it.isEmpty() }) return null
            val keys = parts.map { vkOf(it) ?: return null }
            return KeyChord(keys)
        }

        fun vkOf(name: String): Int? {
            NAMED[name]?.let { return it }
            if (name.startsWith("vk:")) {
                val code = name.removePrefix("vk:")
                return (if (code.startsWith("0x")) code.drop(2).toIntOrNull(16) else code.toIntOrNull())
                    ?.takeIf { it in 1..0xFE }
            }
            if (name.length == 1) {
                val c = name[0]
                if (c in 'a'..'z') return 0x41 + (c - 'a')
                if (c in '0'..'9') return 0x30 + (c - '0')
            }
            if (FUNCTION_KEY.matches(name)) return 0x70 + name.drop(1).toInt() - 1
            return null
        }
    }
}
