package net.reiga7953.hidarite.receiver.csp

import java.io.ByteArrayOutputStream
import java.net.URI

/*
 * クリスタのコンパニオンモード（スマートフォンを左手デバイスにする機能）の通信の形。
 *
 * 公式の資料は無いので、chocolatkey/clipremote（MIT）と andyubird/LumaPaletteCSP の PROTOCOL.md の調べにならっている。
 * クリスタの更新で変わることがある。
 */

/**
 * 「スマートフォンと接続」の QR コードに入っている接続先。クリスタでその画面を開くたびに、ポートとパスワードが変わる。
 * @param hosts クリスタが待ち受けている IPv4 アドレス（PC のネットワークごと）
 * @param generation 通信の版（例: `G#1:2022.12`）。認証のときにそのまま返す
 */
data class CompanionPairing(val hosts: List<String>, val port: Int, val password: String, val generation: String) {
    // パスワードはログに出さない
    override fun toString() = "CompanionPairing(hosts=$hosts, port=$port, generation=$generation)"

    companion object {
        const val HOST = "companion.clip-studio.com"

        /** QR コードの URL（`https://companion.clip-studio.com/rc/ja-jp?s=...`）を読む。クリスタの URL でなければ null。 */
        fun parse(url: String): CompanionPairing? {
            val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
            if (!uri.scheme.equals("https", ignoreCase = true) || !uri.host.equals(HOST, ignoreCase = true)) return null
            val s = uri.rawQuery?.split('&')?.firstOrNull { it.substringBefore('=') == "s" }?.substringAfter('=', "") ?: return null
            val bytes = hexToBytes(s) ?: return null
            val fields = CompanionCrypto.xor(bytes, CompanionCrypto.REMOTE_KEY).decodeToString().split('\t')
            if (fields.size != 4) return null
            val hosts = fields[0].split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val port = fields[1].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            if (hosts.isEmpty() || fields[2].isEmpty() || fields[3].isEmpty()) return null
            return CompanionPairing(hosts, port, fields[2], fields[3])
        }
    }
}

/** QR コードとパスワードを隠すのに使う、7 バイトの鍵を繰り返す XOR。 */
object CompanionCrypto {
    val REMOTE_KEY = byteArrayOf(0x74, 0xB2.toByte(), 0x92.toByte(), 0x5B, 0x4A, 0x21, 0xDA.toByte())
    private val AUTH_KEY = byteArrayOf(0xB6.toByte(), 0xD5.toByte(), 0x92.toByte(), 0xC4.toByte(), 0xA7.toByte(), 0x83.toByte(), 0xE1.toByte())

    /** つなぎ直すとき、元のパスワードの代わりに送る決まり文句。 */
    const val RECONNECT_MARKER = "{{(([[reconnection request marker]]))}}\r\n"

    fun xor(data: ByteArray, key: ByteArray): ByteArray = ByteArray(data.size) { (data[it].toInt() xor key[it % key.size].toInt()).toByte() }

    /** 認証で送る形（XOR して 16 進の文字列）にする。 */
    fun authToken(password: String): String = xor(password.encodeToByteArray(), AUTH_KEY).joinToString("") { "%02x".format(it) }
}

private fun hexToBytes(text: String): ByteArray? {
    if (text.isEmpty() || text.length % 2 != 0) return null
    return ByteArray(text.length / 2) { i -> text.substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: return null }
}

enum class PacketType(val code: Byte) {
    /** 相手への命令（クリスタからの知らせも同じ形で届く）。 */
    COMMAND(0x01),

    /** 命令がうまくいった返事。 */
    SUCCESS(0x06),

    /** 命令が失敗した返事。 */
    ERROR(0x15),
    ;

    companion object {
        fun of(code: Byte): PacketType? = entries.firstOrNull { it.code == code }
    }
}

/**
 * 1 つのメッセージ。返事は命令と同じ command と serial を持つ。
 * @param detail JSON の文字列（中身が無ければ空）
 */
data class Packet(val type: PacketType, val command: String, val serial: Long, val detail: String = "")

/**
 * メッセージの区切り方。`<種類 1 バイト>$tcp_remote_command_protocol_version=1.0 RS $command=名前 RS $serial=番号 RS $detail=中身 RS 0`
 * （RS は 0x1E）。中身には 0x00〜0x06・0x0E〜0x1F・0x7F を入れられないので、0x00 がそのまま区切りになる。
 */
object CompanionFrames {
    private const val HEADER = "\$tcp_remote_command_protocol_version=1.0"
    private const val RS = '\u001e'

    fun encode(packet: Packet): ByteArray {
        val text = "$HEADER$RS\$command=${packet.command}$RS\$serial=${packet.serial}$RS\$detail=${packet.detail}$RS"
        return byteArrayOf(packet.type.code) + text.encodeToByteArray() + byteArrayOf(0)
    }

    /** 区切りの 0 を除いた 1 つ分を読む。形が違えば null。 */
    fun decode(frame: ByteArray): Packet? {
        if (frame.isEmpty()) return null
        val type = PacketType.of(frame[0]) ?: return null
        val text = frame.copyOfRange(1, frame.size).decodeToString().removeSuffix(RS.toString())
        val fields = text.split(RS, limit = 4)
        if (fields.size != 4 || fields[0] != HEADER) return null
        val command = fields[1].removePrefix("\$command=").takeIf { it != fields[1] && it.isNotEmpty() } ?: return null
        val serial = fields[2].removePrefix("\$serial=").takeIf { it != fields[2] }?.toLongOrNull() ?: return null
        val detail = fields[3].removePrefix("\$detail=").takeIf { it != fields[3] } ?: return null
        return Packet(type, command, serial, detail)
    }
}

/** 受け取ったバイト列を溜めて、区切りごとにメッセージにする。 */
class FrameReader {
    private val buffer = ByteArrayOutputStream()
    private var overflow = false

    fun feed(bytes: ByteArray, length: Int = bytes.size): List<Packet> {
        val packets = mutableListOf<Packet>()
        for (i in 0 until length) {
            val b = bytes[i]
            if (b.toInt() == 0) {
                if (!overflow) CompanionFrames.decode(buffer.toByteArray())?.let(packets::add)
                buffer.reset()
                overflow = false
            } else if (buffer.size() < MAX_FRAME_BYTES) {
                buffer.write(b.toInt())
            } else {
                overflow = true
            }
        }
        return packets
    }

    private companion object {
        /** これより長いメッセージ（キャンバスのプレビューなど）は使わないので、溜めずに捨てる。 */
        const val MAX_FRAME_BYTES = 4 * 1024 * 1024
    }
}
