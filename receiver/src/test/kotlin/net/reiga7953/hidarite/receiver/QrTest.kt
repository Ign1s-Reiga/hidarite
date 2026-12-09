package net.reiga7953.hidarite.receiver

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class QrTest {
    @Test
    fun virtualAdaptersAndUnusualAddressesComeLast() {
        val sorted = ConnectionUrls.sort(
            listOf(
                "vEthernet (WSL (Hyper-V firewall))" to "172.20.240.1",
                "Ethernet" to "10.0.0.5",
                "Wi-Fi" to "192.168.1.20",
                "Ethernet 2" to "169.254.10.2",
            ),
        )
        assertEquals(
            listOf("192.168.1.20", "10.0.0.5", "169.254.10.2", "172.20.240.1"),
            sorted.map { it.second },
        )
    }

    @Test
    fun svgContainsModules() {
        val svg = QrPage.svg("http://192.168.1.20:7953/?t=abc")
        assertTrue(svg.startsWith("<svg"))
        assertTrue(svg.contains("<path fill=\"#000\" d=\"M"))
    }

    @Test
    fun htmlEscapesInterfaceNames() {
        val html = QrPage.html(listOf(ConnectionUrl("<Wi-Fi>", "192.168.1.20", "http://192.168.1.20:7953/?t=abc")))
        assertTrue(html.contains("&lt;Wi-Fi&gt;"))
        assertFalse(html.contains("<Wi-Fi>"))
    }
}
