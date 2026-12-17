package net.reiga7953.hidarite.receiver.csp

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import net.reiga7953.hidarite.protocol.CompanionState
import java.io.File
import java.net.InetAddress
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * クリスタのコンパニオンモードとのつながりを保つ。
 *
 * iPad で読んだ QR コードの URL を [pair] に渡すとつなぎ、次につなぎ直すための情報を [sessionFile] に保存する。
 * 切れたら保存した情報でつなぎ直し続ける（クリスタで「スマートフォンと接続」の画面を開き直すとポートが変わるので、そのときは読み直しが要る）。
 */
class CspCompanion(private val sessionFile: File, private val log: (String) -> Unit) {
    @Volatile
    private var session: CompanionSession? = CompanionSession.load(sessionFile)

    @Volatile
    private var client: CompanionClient? = null

    /** 今のつながり方。iPad の設定画面に出す。 */
    @Volatile
    var state: CompanionState = if (session == null) CompanionState.UNPAIRED else CompanionState.CONNECTING
        private set

    /** つないだ直後に呼ばれる（つなぎ直したときも）。 */
    @Volatile
    var onConnected: (CompanionClient) -> Unit = {}

    private val pairRequests = LinkedBlockingQueue<String>()

    /** つなぎ続けるスレッドを始める。 */
    fun start() {
        thread(isDaemon = true, name = "csp-companion") { keepConnected() }
    }

    /** QR コードの URL でつなぐ。すぐ戻り、つなぐのは裏で行う。 */
    fun pair(url: String) {
        pairRequests.offer(url)
    }

    /** つながっていれば、その接続。 */
    fun client(): CompanionClient? = client?.takeIf { it.isOpen }

    private fun keepConnected() {
        while (true) {
            val waitMs = if (client?.isOpen == true) HEARTBEAT_INTERVAL_MS else RETRY_INTERVAL_MS
            val url = pairRequests.poll(waitMs, TimeUnit.MILLISECONDS)
            try {
                if (url != null) {
                    pairWith(url)
                    continue
                }
                val current = client
                if (current != null) {
                    if (current.isOpen) {
                        // 「使っている」と知らせ続けないと、クリスタは状態を返さなくなる
                        current.send("TellHeartbeat", HEARTBEAT)
                        continue
                    }
                    client = null
                    changeState(CompanionState.RETRYING, "クリスタとの接続が切れました。つなぎ直します")
                }
                val saved = session
                if (saved != null && state != CompanionState.EXPIRED) reconnect(saved)
            } catch (e: Exception) {
                log("クリスタとの通信で問題が起きました: ${e.message}")
            }
        }
    }

    private fun pairWith(url: String) {
        val pairing = CompanionPairing.parse(url)
        if (pairing == null) {
            log("クリスタの QR コードとして読めませんでした")
            return
        }
        val hosts = pairing.hosts.filter(::isThisComputer)
        if (hosts.isEmpty()) {
            log("この QR コードは、受信アプリを動かしている PC のクリスタのものではありません")
            return
        }
        client?.close()
        client = null
        changeState(CompanionState.CONNECTING)
        val connected = CompanionClient.connect(hosts, pairing.port)
        if (connected == null) {
            log("クリスタにつながりませんでした。クリスタの「スマートフォンと接続」の画面を開いたまま、QR コードを読み直してください")
            changeState(if (session == null) CompanionState.UNPAIRED else CompanionState.EXPIRED)
            return
        }
        // 次につなぎ直すときのパスワード。クリスタが覚えておく
        val next = newPassword()
        when (val result = connected.authenticate(pairing.generation, pairing.password, next)) {
            AuthResult.Ok -> {
                val saved = CompanionSession(connected.host, pairing.port, next, pairing.generation)
                session = saved
                saved.save(sessionFile, log)
                connect(connected, "クリスタとつなぎました（コンパニオンモード）")
            }
            is AuthResult.Rejected -> {
                connected.close()
                log("クリスタにつなぐのを断られました（${result.reason}）。QR コードを読み直してください")
                changeState(if (session == null) CompanionState.UNPAIRED else CompanionState.EXPIRED)
            }
            AuthResult.NoAnswer -> {
                connected.close()
                log("クリスタから返事がありませんでした。QR コードを読み直してください")
                changeState(if (session == null) CompanionState.UNPAIRED else CompanionState.EXPIRED)
            }
        }
    }

    private fun reconnect(saved: CompanionSession) {
        val connected = CompanionClient.connect(listOf(saved.host), saved.port)
        if (connected == null) {
            changeState(CompanionState.RETRYING, "クリスタが見つかりません。クリスタを起動し直したときは、iPad でクリスタの QR コードを読み直してください")
            return
        }
        when (val result = connected.authenticate(saved.generation, CompanionCrypto.RECONNECT_MARKER, saved.password)) {
            AuthResult.Ok -> connect(connected, "クリスタとつなぎ直しました（コンパニオンモード）")
            is AuthResult.Rejected -> {
                connected.close()
                if (result.reason == "ServerUnready") {
                    changeState(CompanionState.RETRYING)
                } else {
                    changeState(CompanionState.EXPIRED, "クリスタとつなぎ直せませんでした（${result.reason}）。iPad でクリスタの QR コードを読み直してください")
                }
            }
            AuthResult.NoAnswer -> {
                connected.close()
                changeState(CompanionState.RETRYING)
            }
        }
    }

    private fun connect(connected: CompanionClient, message: String) {
        client = connected
        changeState(CompanionState.CONNECTED, message)
        connected.send("TellHeartbeat", HEARTBEAT)
        runCatching { onConnected(connected) }.onFailure { log("クリスタとつないだあとの準備で問題が起きました: ${it.message}") }
    }

    /** 状態が変わったときだけログを出す（つなぎ直しを続けている間に同じ行を出し続けないように）。 */
    private fun changeState(next: CompanionState, message: String? = null) {
        if (state == next) return
        state = next
        message?.let(log)
    }

    private companion object {
        const val HEARTBEAT_INTERVAL_MS = 1000L
        const val RETRY_INTERVAL_MS = 3000L
        val HEARTBEAT = JsonObject(mapOf("IdleTimerResetRequested" to JsonPrimitive(true)))

        private val random = SecureRandom()

        fun newPassword(): String = ByteArray(8).also(random::nextBytes).joinToString("") { "%02x".format(it) }

        /** QR コードの宛先がこの PC か。別の PC のクリスタには送らない。 */
        fun isThisComputer(host: String): Boolean {
            val address = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
            return address.isLoopbackAddress || runCatching { NetworkInterface.getByInetAddress(address) != null }.getOrDefault(false)
        }
    }
}

/** つなぎ直すための情報。パスワードはクリスタが次に受け付けるもの。 */
data class CompanionSession(val host: String, val port: Int, val password: String, val generation: String) {
    override fun toString() = "CompanionSession(host=$host, port=$port, generation=$generation)"

    fun toJson(): String = JsonObject(
        mapOf(
            "host" to JsonPrimitive(host),
            "port" to JsonPrimitive(port),
            "password" to JsonPrimitive(password),
            "generation" to JsonPrimitive(generation),
        ),
    ).toString()

    fun save(file: File, log: (String) -> Unit) {
        try {
            file.writeText(toJson(), Charsets.UTF_8)
        } catch (e: Exception) {
            log("クリスタの接続情報を保存できませんでした: ${e.message}")
        }
    }

    companion object {
        fun fromJson(text: String): CompanionSession? {
            val body = parseJson(text) as? JsonObject ?: return null
            fun str(key: String) = (body[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
            return CompanionSession(
                host = str("host") ?: return null,
                port = (body["port"] as? JsonPrimitive)?.intOrNull?.takeIf { it in 1..65535 } ?: return null,
                password = str("password") ?: return null,
                generation = str("generation") ?: return null,
            )
        }

        fun load(file: File): CompanionSession? = if (file.isFile) runCatching { fromJson(file.readText(Charsets.UTF_8)) }.getOrNull() else null
    }
}
