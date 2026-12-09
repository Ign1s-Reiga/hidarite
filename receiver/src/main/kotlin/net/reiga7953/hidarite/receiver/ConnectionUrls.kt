package net.reiga7953.hidarite.receiver

import java.net.Inet4Address
import java.net.NetworkInterface

/** iPad から開く URL の候補。 */
data class ConnectionUrl(
    val interfaceName: String,
    val address: String,
    val url: String,
)

object ConnectionUrls {
    /** この PC の IPv4 アドレスごとに、iPad から開く URL を作る。つながりそうな順に並べる。 */
    fun list(port: Int, token: String): List<ConnectionUrl> {
        val candidates = NetworkInterface.getNetworkInterfaces().toList()
            .filter { runCatching { it.isUp && !it.isLoopback && !it.isVirtual }.getOrDefault(false) }
            .flatMap { ni ->
                ni.inetAddresses.toList()
                    .filterIsInstance<Inet4Address>()
                    .map { ni.displayName to it.hostAddress }
            }
        return sort(candidates).map { (name, ip) -> ConnectionUrl(name, ip, url(ip, port, token)) }
    }

    fun url(host: String, port: Int, token: String): String = "http://$host:$port/?t=$token"

    /**
     * 家の LAN でよく使うアドレスを先に、仮想アダプタ（WSL・Hyper-V など）を後ろにする。
     * iPad から届かないアドレスを先頭に出さないための並べ替えで、名前による推測にすぎない。
     */
    internal fun sort(candidates: List<Pair<String, String>>): List<Pair<String, String>> =
        candidates.sortedWith(compareBy({ virtualPenalty(it.first) }, { addressRank(it.second) }))

    private val VIRTUAL_HINTS = listOf(
        "vethernet", "hyper-v", "virtual", "vmware", "virtualbox", "wsl", "docker", "loopback", "bluetooth",
    )

    private fun virtualPenalty(name: String): Int =
        if (VIRTUAL_HINTS.any { name.lowercase().contains(it) }) 1 else 0

    private fun addressRank(ip: String): Int = when {
        ip.startsWith("192.168.") -> 0
        ip.startsWith("10.") -> 1
        isPrivate172(ip) -> 2
        ip.startsWith("169.254.") -> 4 // 自動割り当て（DHCP に失敗したとき）
        else -> 3
    }

    private fun isPrivate172(ip: String): Boolean {
        if (!ip.startsWith("172.")) return false
        val second = ip.split('.').getOrNull(1)?.toIntOrNull() ?: return false
        return second in 16..31
    }
}
