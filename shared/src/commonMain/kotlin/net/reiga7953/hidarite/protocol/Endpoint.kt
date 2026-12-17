package net.reiga7953.hidarite.protocol

/**
 * 受信アプリの接続先。受信アプリの QR コードに入っている URL（`http://192.168.0.10:7953/?t=xxxx`）と同じ形。
 */
data class Endpoint(val host: String, val port: Int, val token: String) {
    /** QR コードに入れる URL。Web 版はこの URL をそのまま開く。 */
    fun url(): String = "http://$host:$port/?t=$token"

    companion object {
        /**
         * QR コードなどから読み取った URL を接続先にする。hidarite の URL でなければ null。
         * ポートが無いときは http の既定の 80 にする。
         */
        fun parse(text: String): Endpoint? {
            val trimmed = text.trim()
            if (!trimmed.startsWith(SCHEME, ignoreCase = true)) return null
            val rest = trimmed.substring(SCHEME.length)
            val authorityEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) rest.length else it }
            val authority = rest.substring(0, authorityEnd)
            val (host, portText) = splitHostPort(authority) ?: return null
            if (host.isEmpty()) return null
            val port = if (portText == null) 80 else portText.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null

            val queryStart = rest.indexOf('?', authorityEnd)
            if (queryStart < 0) return null
            val query = rest.substring(queryStart + 1).substringBefore('#')
            val token = query.split('&')
                .firstOrNull { it.substringBefore('=') == "t" }
                ?.substringAfter('=', "")
                ?.let(::percentDecode)
                ?: return null
            if (token.isEmpty()) return null
            return Endpoint(host, port, token)
        }

        private const val SCHEME = "http://"

        /** 「host」「host:port」「[IPv6]」「[IPv6]:port」を分ける。 */
        private fun splitHostPort(authority: String): Pair<String, String?>? {
            if (authority.startsWith("[")) {
                val close = authority.indexOf(']')
                if (close < 0) return null
                val host = authority.substring(1, close)
                val after = authority.substring(close + 1)
                return when {
                    after.isEmpty() -> host to null
                    after.startsWith(":") -> host to after.substring(1)
                    else -> null
                }
            }
            val colon = authority.lastIndexOf(':')
            return if (colon < 0) authority to null else authority.substring(0, colon) to authority.substring(colon + 1)
        }

        private fun percentDecode(text: String): String? {
            if ('%' !in text && '+' !in text) return text
            val bytes = mutableListOf<Byte>()
            var i = 0
            while (i < text.length) {
                val c = text[i]
                when {
                    c == '%' -> {
                        if (i + 2 >= text.length) return null
                        bytes += text.substring(i + 1, i + 3).toIntOrNull(16)?.toByte() ?: return null
                        i += 3
                    }
                    c == '+' -> {
                        bytes += ' '.code.toByte()
                        i++
                    }
                    else -> {
                        bytes += c.toString().encodeToByteArray().toList()
                        i++
                    }
                }
            }
            return bytes.toByteArray().decodeToString()
        }
    }
}

/** クリスタの「スマートフォンと接続」の QR コードの URL（`https://companion.clip-studio.com/...`）。中身は受信アプリが読む。 */
object CompanionLink {
    fun matches(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.startsWith("https://companion.clip-studio.com/", ignoreCase = true) && trimmed.none { it.isWhitespace() }
    }
}
