package net.reiga7953.hidarite.receiver.csp

import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * テスト用の、クリスタのコンパニオンモードの待ち受けの代わり。届いた命令を覚えて、[reply] の返事を返す。
 * 認証は、QR コードのパスワードか、前回の認証で受け取った次のパスワード（とつなぎ直しの決まり文句）だけ通す。
 */
class FakeClipStudio(private val password: String = "qr-pass") : Closeable {
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val sockets = CopyOnWriteArrayList<Socket>()

    /** 届いた命令（認証の中身は除いて、名前と中身）。 */
    val received = CopyOnWriteArrayList<Packet>()

    /** 命令の名前から返事の中身（JSON）を返す。null なら空の返事。 */
    @Volatile
    var reply: (Packet) -> String? = { null }

    /** 前回の認証で受け取った、次につなぎ直すときのパスワード（の送られてきた形）。 */
    @Volatile
    var nextToken: String? = null

    val port: Int get() = server.localPort

    init {
        thread(isDaemon = true, name = "fake-csp-accept") {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                sockets += socket
                thread(isDaemon = true, name = "fake-csp-conn") { serve(socket) }
            }
        }
    }

    /** QR コードの URL を作る。 */
    fun pairingUrl(generation: String = "G#1:2022.12"): String {
        val plain = "127.0.0.1\t$port\t$password\t$generation".encodeToByteArray()
        val hex = CompanionCrypto.xor(plain, CompanionCrypto.REMOTE_KEY).joinToString("") { "%02x".format(it) }
        return "https://companion.clip-studio.com/rc/ja-jp?s=$hex"
    }

    /** つながっている接続を全部切る（クリスタ側から切れたときの代わり）。 */
    fun dropConnections() {
        sockets.forEach { runCatching { it.close() } }
        sockets.clear()
    }

    /** クリスタからの知らせを送る。 */
    fun push(command: String, serial: Long, detail: String = "") {
        val bytes = CompanionFrames.encode(Packet(PacketType.COMMAND, command, serial, detail))
        sockets.forEach { socket -> runCatching { socket.getOutputStream().apply { write(bytes); flush() } } }
    }

    private fun serve(socket: Socket) {
        val reader = FrameReader()
        val buffer = ByteArray(4096)
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        while (true) {
            val n = runCatching { input.read(buffer) }.getOrDefault(-1)
            if (n < 0) break
            for (packet in reader.feed(buffer, n)) {
                received += packet
                // こちらが送った知らせへの返事
                if (packet.type != PacketType.COMMAND) continue
                val (type, detail) = if (packet.command == "Authenticate") authenticate(packet) else PacketType.SUCCESS to (reply(packet) ?: "")
                val bytes = CompanionFrames.encode(Packet(type, packet.command, packet.serial, detail))
                synchronized(output) {
                    output.write(bytes)
                    output.flush()
                }
            }
        }
    }

    private fun authenticate(packet: Packet): Pair<PacketType, String> {
        val fields = Regex("\"([^\"]*)\"").findAll(packet.detail).map { it.groupValues[1] }.toList()
        val current = fields.getOrNull(1)
        val ok = current == CompanionCrypto.authToken(password) ||
            (current == CompanionCrypto.authToken(CompanionCrypto.RECONNECT_MARKER) && fields.getOrNull(2) == nextToken)
        if (!ok) return PacketType.ERROR to """{"AuthErrorReason":"PasswordMismatch"}"""
        nextToken = fields.getOrNull(2)
        return PacketType.SUCCESS to """{"AuthErrorReason":"Unknown","RemoteCommandSpecVersionOfServer":"G#1:2022.12","IsQuickAccessAvailable":true}"""
    }

    override fun close() {
        runCatching { server.close() }
        dropConnections()
    }
}
