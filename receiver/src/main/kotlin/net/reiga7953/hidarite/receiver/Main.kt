package net.reiga7953.hidarite.receiver

import net.reiga7953.hidarite.receiver.csp.ClipStudioActions
import net.reiga7953.hidarite.receiver.csp.CspCompanion
import net.reiga7953.hidarite.receiver.input.AppFilter
import net.reiga7953.hidarite.receiver.input.AppProbe
import net.reiga7953.hidarite.receiver.input.InputSink
import net.reiga7953.hidarite.receiver.input.LoggingInputSink
import net.reiga7953.hidarite.receiver.input.NoAppProbe
import net.reiga7953.hidarite.receiver.input.Win32AppProbe
import net.reiga7953.hidarite.receiver.input.Win32InputSink
import java.awt.Desktop
import java.net.URI
import java.time.LocalTime
import java.time.format.DateTimeFormatter

fun main(args: Array<String>) {
    val config = ReceiverConfig.load(args)
    val filter = AppFilter(config.targetApps)
    val probe: AppProbe = if (isWindows()) Win32AppProbe() else NoAppProbe
    val sink: InputSink = if (isWindows()) {
        if (filter.targets.isEmpty()) {
            log("入力を送るアプリが指定されていないので、前面のどのウィンドウにも送ります")
        } else {
            log("入力を送るアプリ: ${filter.targets.joinToString()}（前面のウィンドウがこれ以外なら送りません）")
        }
        Win32InputSink(::log, filter, probe)
    } else {
        log("Windows 以外なので、キー入力は送らずにログに出すだけにします")
        LoggingInputSink(::log)
    }
    printBanner(config)
    val qrPage = "http://localhost:${config.port}/qr"
    // ジェスチャーの送り方は、今前面にあるアプリに合わせて切り替える
    val currentProfile = { config.profileFor(filter.match(probe.foregroundApp())) }
    // ボタンなどの割り当ても、前面のアプリに合わせて切り替える（iPad で固定もできる）
    val layoutProfiles = LayoutProfileSwitcher(LayoutProfileStore(config.layoutProfilesFile, ::log))
    // クリスタのコンパニオンモード。iPad でクリスタの QR コードを読むとつなぐ（一度つなげば、つなぎ直しは自動）
    val companion = CspCompanion(config.companionSessionFile, ::log)
    // つないでいて前面がクリスタなら、つまみの値やクイックアクセスの項目をクリスタに直接頼む
    val remote = ClipStudioActions(companion, ::log) { probe.foregroundApp()?.contains(CLIP_STUDIO_PAINT, ignoreCase = true) == true }
    companion.onConnected = remote::onConnected
    companion.start()
    runServer(config, sink, currentProfile, layoutProfiles, probe::foregroundApp, companion, remote) {
        log("接続用の QR コード: $qrPage")
        if (config.openQrOnStart) openInBrowser(qrPage)
    }
}

/** クリスタの実行ファイル名（CLIPStudioPaint.exe）に含まれる文字列。 */
private const val CLIP_STUDIO_PAINT = "clipstudiopaint"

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
