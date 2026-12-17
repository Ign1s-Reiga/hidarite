package net.reiga7953.hidarite.receiver

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ServerReady
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.content.staticResources
import io.ktor.server.netty.Netty
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.reiga7953.hidarite.protocol.Message
import net.reiga7953.hidarite.protocol.ServerMessage
import net.reiga7953.hidarite.receiver.csp.ClipStudioRemote
import net.reiga7953.hidarite.receiver.csp.CspCompanion
import net.reiga7953.hidarite.receiver.input.InputSink
import java.net.InetAddress

/**
 * Web 版を配信し、/ws で iPad からのメッセージを受ける。
 * キー入力を流せる口なので、URL のトークンが一致しない接続は切る。
 *
 * /qr は接続用の QR コードのページ。トークンが見えてしまうので、この PC からのアクセスにだけ答える。
 *
 * つないでいる間は前面のアプリを見張り、使うレイアウトのプロファイルが変わったら iPad に送る。
 * クリスタ（コンパニオンモード）とのつながり方も、変わったら送る。
 *
 * @param currentProfile 今の前面のアプリに合ったジェスチャーの送り方を返す
 * @param layoutProfiles ボタンなどの割り当てをどれにするか決める
 * @param foregroundApp 前面のアプリの実行ファイル名を返す（分からなければ null）
 * @param companion クリスタのコンパニオンモード。iPad から届いたクリスタの QR コードでつなぐ
 * @param remote コンパニオンモードでクリスタに直接頼む操作
 * @param onReady 待ち受けを始めたときに呼ばれる
 */
fun runServer(
    config: ReceiverConfig,
    sink: InputSink,
    currentProfile: () -> Profile,
    layoutProfiles: LayoutProfileSwitcher,
    foregroundApp: () -> String?,
    companion: CspCompanion,
    remote: ClipStudioRemote,
    onReady: () -> Unit = {},
) {
    embeddedServer(Netty, port = config.port, host = "0.0.0.0") {
        install(WebSockets)
        monitor.subscribe(ServerReady) { onReady() }
        routing {
            webSocket("/ws") {
                if (call.request.queryParameters["t"] != config.token) {
                    log("トークンが違う接続を拒否しました")
                    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "invalid token"))
                    return@webSocket
                }
                val translator = Translator(currentProfile, sink, ::log, remote)
                // iPad でプロファイルが選ばれたら、次の見張りを待たずにすぐ送る
                val wake = Channel<Unit>(Channel.CONFLATED)
                val watcher = launch {
                    var last: ServerMessage.Profiles? = null
                    var lastCompanion: ServerMessage.CompanionStatus? = null
                    while (isActive) {
                        val state = layoutProfiles.state(foregroundApp())
                        if (state != null && state != last) {
                            if (state.current != last?.current) log("プロファイル: ${state.current.name}${if (state.auto) "（自動）" else "（固定）"}")
                            outgoing.send(Frame.Text(state.encode()))
                            last = state
                        }
                        val companionStatus = ServerMessage.CompanionStatus(companion.state)
                        if (companionStatus != lastCompanion) {
                            outgoing.send(Frame.Text(companionStatus.encode()))
                            lastCompanion = companionStatus
                        }
                        withTimeoutOrNull(PROFILE_WATCH_INTERVAL_MS) { wake.receive() }
                    }
                }
                try {
                    for (frame in incoming) {
                        if (frame !is Frame.Text) continue
                        val text = frame.readText()
                        val message = Message.decode(text)
                        if (message == null) {
                            log("解釈できないメッセージ: $text")
                            continue
                        }
                        if (message is Message.SelectProfile) {
                            layoutProfiles.select(message.name)
                            wake.trySend(Unit)
                            continue
                        }
                        if (message is Message.PairCompanion) {
                            // URL にはパスワードが入っているので、ログには出さない
                            log("iPad からクリスタの QR コードが届きました。クリスタにつなぎます")
                            companion.pair(message.url)
                            continue
                        }
                        synchronized(sink) { translator.handle(message) }
                    }
                } finally {
                    watcher.cancel()
                    synchronized(sink) { translator.releaseAll() }
                    log("iPad が切断しました")
                }
            }
            get("/qr") {
                if (!isLoopback(call.request.local.remoteAddress)) {
                    call.respondText(
                        "このページは受信アプリを動かしている PC からだけ開けます",
                        ContentType.Text.Plain.withParameter("charset", "utf-8"),
                        HttpStatusCode.Forbidden,
                    )
                    return@get
                }
                val urls = ConnectionUrls.list(config.port, config.token)
                call.respondText(QrPage.html(urls), ContentType.Text.Html.withParameter("charset", "utf-8"))
            }
            staticResources("/", "web")
        }
    }.start(wait = true)
}

/** 前面のアプリを見に行く間隔。 */
private const val PROFILE_WATCH_INTERVAL_MS = 300L

private fun isLoopback(address: String): Boolean =
    runCatching { InetAddress.getByName(address).isLoopbackAddress }.getOrDefault(false)
