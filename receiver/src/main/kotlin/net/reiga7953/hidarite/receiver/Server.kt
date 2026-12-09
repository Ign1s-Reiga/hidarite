package net.reiga7953.hidarite.receiver

import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.content.staticResources
import io.ktor.server.netty.Netty
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import net.reiga7953.hidarite.protocol.Message
import net.reiga7953.hidarite.receiver.input.InputSink

/**
 * Web 版を配信し、/ws で iPad からのメッセージを受ける。
 * キー入力を流せる口なので、URL のトークンが一致しない接続は切る。
 */
fun runServer(config: ReceiverConfig, sink: InputSink) {
    embeddedServer(Netty, port = config.port, host = "0.0.0.0") {
        install(WebSockets)
        routing {
            webSocket("/ws") {
                if (call.request.queryParameters["t"] != config.token) {
                    log("トークンが違う接続を拒否しました")
                    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "invalid token"))
                    return@webSocket
                }
                val translator = Translator(config.profile, sink, ::log)
                try {
                    for (frame in incoming) {
                        if (frame !is Frame.Text) continue
                        val text = frame.readText()
                        val message = Message.decode(text)
                        if (message == null) {
                            log("解釈できないメッセージ: $text")
                            continue
                        }
                        synchronized(sink) { translator.handle(message) }
                    }
                } finally {
                    synchronized(sink) { translator.releaseAll() }
                    log("iPad が切断しました")
                }
            }
            staticResources("/", "web")
        }
    }.start(wait = true)
}
