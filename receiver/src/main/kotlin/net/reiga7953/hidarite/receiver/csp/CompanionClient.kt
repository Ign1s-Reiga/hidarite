package net.reiga7953.hidarite.receiver.csp

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * クリスタのコンパニオンモードの待ち受けにつないだ 1 本の接続。
 * 命令を送って返事を待つ（[request]）か、待たずに送る（[send]）。クリスタからの知らせには自動で返事をして [onPush] に渡す。
 */
class CompanionClient(private val socket: Socket) : Closeable {
    private val output: OutputStream = socket.getOutputStream()
    private val pending = ConcurrentHashMap<Long, CompletableFuture<Packet>>()
    private val nextSerial = AtomicLong(0)
    private val closed = AtomicBoolean(false)

    /** クリスタから届いた知らせ。読み取りのスレッドから呼ばれる。 */
    @Volatile
    var onPush: (Packet) -> Unit = {}

    val isOpen: Boolean get() = !closed.get()

    /** つないだ先の IP アドレス。 */
    val host: String get() = socket.inetAddress.hostAddress

    /** 読み取りを始める。 */
    fun start(): CompanionClient {
        thread(isDaemon = true, name = "csp-companion-read") { readLoop() }
        return this
    }

    /** 命令を送って返事を待つ。返事が来ない・切れたときは null。 */
    fun request(command: String, detail: JsonElement? = null, timeoutMs: Long = DEFAULT_TIMEOUT_MS): Packet? {
        val serial = nextSerial.incrementAndGet()
        val future = CompletableFuture<Packet>()
        pending[serial] = future
        return try {
            write(Packet(PacketType.COMMAND, command, serial, detail?.toString() ?: ""))
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            null
        } finally {
            pending.remove(serial)
        }
    }

    /** 返事を待たずに送る。切れていれば何もしない。 */
    fun send(command: String, detail: JsonElement? = null) {
        runCatching { write(Packet(PacketType.COMMAND, command, nextSerial.incrementAndGet(), detail?.toString() ?: "")) }
    }

    private fun write(packet: Packet) {
        if (closed.get()) throw IOException("closed")
        val bytes = CompanionFrames.encode(packet)
        try {
            synchronized(output) {
                output.write(bytes)
                output.flush()
            }
        } catch (e: IOException) {
            close()
            throw e
        }
    }

    private fun readLoop() {
        val reader = FrameReader()
        val buffer = ByteArray(8192)
        try {
            val input = socket.getInputStream()
            while (!closed.get()) {
                val n = input.read(buffer)
                if (n < 0) break
                for (packet in reader.feed(buffer, n)) handle(packet)
            }
        } catch (_: IOException) {
            // 切れた
        } finally {
            close()
        }
    }

    private fun handle(packet: Packet) {
        if (packet.type == PacketType.COMMAND) {
            // クリスタからの知らせには、同じ名前と番号で「受け取った」と返す
            runCatching { write(Packet(PacketType.SUCCESS, packet.command, packet.serial)) }
            runCatching { onPush(packet) }
            return
        }
        // 返事を待たずに送った命令の返事は、待っている人がいないので捨てる
        pending.remove(packet.serial)?.complete(packet)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { socket.close() }
        pending.values.forEach { it.completeExceptionally(IOException("closed")) }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 3000L
        private const val CONNECT_TIMEOUT_MS = 1500

        /** hosts を順に試して、最初につながったところで読み取りを始める。どこにもつながらなければ null。 */
        fun connect(hosts: List<String>, port: Int): CompanionClient? {
            for (host in hosts) {
                val socket = Socket()
                try {
                    socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
                    socket.tcpNoDelay = true
                    return CompanionClient(socket).start()
                } catch (e: IOException) {
                    runCatching { socket.close() }
                }
            }
            return null
        }
    }
}

/** 認証の結果。 */
sealed interface AuthResult {
    data object Ok : AuthResult

    /** 断られた。reason は `PasswordMismatch`（QR コードが古い）・`VersionMismatch`・`ServerUnready` など。 */
    data class Rejected(val reason: String) : AuthResult

    /** 返事が来なかった。 */
    data object NoAnswer : AuthResult
}

/**
 * 認証する。最初は QR コードのパスワード、つなぎ直すときは [CompanionCrypto.RECONNECT_MARKER] を current に入れる。
 * next は次につなぎ直すときのパスワードで、クリスタが覚えておく（つなぎ直すときも、前回と同じ next を送る）。
 */
fun CompanionClient.authenticate(generation: String, current: String, next: String): AuthResult {
    val detail = JsonArray(listOf(JsonPrimitive(generation), JsonPrimitive(CompanionCrypto.authToken(current)), JsonPrimitive(CompanionCrypto.authToken(next))))
    val reply = request("Authenticate", detail) ?: return AuthResult.NoAnswer
    return when (val body = parseJson(reply.detail)) {
        // 失敗の理由が無い（"Unknown" か空）なら通った
        is JsonObject -> {
            val reason = (body["AuthErrorReason"] as? JsonPrimitive)?.contentOrNull
            if (reason == null || reason == "" || reason == "Unknown") AuthResult.Ok else AuthResult.Rejected(reason)
        }
        is JsonArray -> if ((body.firstOrNull() as? JsonPrimitive)?.booleanOrNull == true) AuthResult.Ok else AuthResult.Rejected("Unknown")
        else -> if (reply.type == PacketType.SUCCESS) AuthResult.Ok else AuthResult.Rejected("Unknown")
    }
}

internal fun parseJson(text: String): JsonElement? =
    if (text.isBlank()) null else runCatching { kotlinx.serialization.json.Json.parseToJsonElement(text) }.getOrNull()
