package net.reiga7953.hidarite.receiver

import net.reiga7953.hidarite.receiver.input.InputSink
import net.reiga7953.hidarite.receiver.input.LoggingInputSink
import net.reiga7953.hidarite.receiver.input.Win32InputSink
import java.net.Inet4Address
import java.net.NetworkInterface
import java.time.LocalTime
import java.time.format.DateTimeFormatter

fun main(args: Array<String>) {
    val config = ReceiverConfig.load(args)
    val sink: InputSink = if (isWindows()) {
        Win32InputSink(::log)
    } else {
        log("Windows 以外なので、キー入力は送らずにログに出すだけにします")
        LoggingInputSink(::log)
    }
    printBanner(config)
    runServer(config, sink)
}

private fun isWindows(): Boolean = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)

private fun printBanner(config: ReceiverConfig) {
    println()
    println("hidarite 受信アプリ（ポート ${config.port}）")
    println("iPad の Safari で、同じネットワークにある次のどれかを開いてください:")
    val addresses = NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback && !it.isVirtual }
        .flatMap { ni ->
            ni.inetAddresses.toList()
                .filterIsInstance<Inet4Address>()
                .map { ni.displayName to it.hostAddress }
        }
    if (addresses.isEmpty()) {
        println("  （ネットワークが見つかりません）")
    }
    for ((name, ip) in addresses) {
        println("  http://$ip:${config.port}/?t=${config.token}    [$name]")
    }
    println("同じ PC のブラウザで試すなら: http://localhost:${config.port}/?t=${config.token}")
    println()
}

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss")

fun log(message: String) {
    println("[${LocalTime.now().format(timeFormat)}] $message")
}
