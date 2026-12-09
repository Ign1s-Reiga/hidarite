package net.reiga7953.hidarite.receiver

import net.reiga7953.hidarite.receiver.input.AppFilter
import net.reiga7953.hidarite.receiver.input.InputSink
import net.reiga7953.hidarite.receiver.input.LoggingInputSink
import net.reiga7953.hidarite.receiver.input.Win32AppProbe
import net.reiga7953.hidarite.receiver.input.Win32InputSink
import java.awt.Desktop
import java.net.URI
import java.time.LocalTime
import java.time.format.DateTimeFormatter

fun main(args: Array<String>) {
    val config = ReceiverConfig.load(args)
    val sink: InputSink = if (isWindows()) {
        val filter = AppFilter(config.targetApps)
        if (filter.targets.isEmpty()) {
            log("入力を送るアプリが指定されていないので、前面のどのウィンドウにも送ります")
        } else {
            log("入力を送るアプリ: ${filter.targets.joinToString()}（前面のウィンドウがこれ以外なら送りません）")
        }
        Win32InputSink(::log, filter, Win32AppProbe())
    } else {
        log("Windows 以外なので、キー入力は送らずにログに出すだけにします")
        LoggingInputSink(::log)
    }
    printBanner(config)
    val qrPage = "http://localhost:${config.port}/qr"
    runServer(config, sink) {
        log("接続用の QR コード: $qrPage")
        if (config.openQrOnStart) openInBrowser(qrPage)
    }
}

private fun isWindows(): Boolean = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)

private fun printBanner(config: ReceiverConfig) {
    println()
    println("hidarite 受信アプリ（ポート ${config.port}）")
    println("iPad の Safari で、同じネットワークにある次のどれかを開いてください:")
    val urls = ConnectionUrls.list(config.port, config.token)
    if (urls.isEmpty()) {
        println("  （ネットワークが見つかりません）")
    }
    for (u in urls) {
        println("  ${u.url}    [${u.interfaceName}]")
    }
    println("同じ PC のブラウザで試すなら: ${ConnectionUrls.url("localhost", config.port, config.token)}")
    println()
}

private fun openInBrowser(url: String) {
    try {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            Desktop.getDesktop().browse(URI(url))
        } else {
            log("ブラウザを自動で開けませんでした。上の URL を PC のブラウザで開いてください")
        }
    } catch (e: Exception) {
        log("ブラウザを開けませんでした: ${e.message}")
    }
}

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss")

fun log(message: String) {
    println("[${LocalTime.now().format(timeFormat)}] $message")
}
