package net.reiga7953.hidarite

import net.reiga7953.hidarite.protocol.CompanionLink
import net.reiga7953.hidarite.protocol.Endpoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EndpointTest {
    @Test
    fun parsesReceiverUrl() {
        assertEquals(
            Endpoint("192.168.0.10", 7953, "abcDEF123"),
            Endpoint.parse("http://192.168.0.10:7953/?t=abcDEF123"),
        )
    }

    @Test
    fun roundTripsThroughUrl() {
        val endpoint = Endpoint("10.0.0.5", 8080, "tok")
        assertEquals(endpoint, Endpoint.parse(endpoint.url()))
    }

    @Test
    fun acceptsVariations() {
        // 前後の空白、大文字のスキーム、ほかのパラメータ、パスなし、ポートなし
        assertEquals(Endpoint("pc.local", 7953, "x"), Endpoint.parse("  HTTP://pc.local:7953/?a=1&t=x#top \n"))
        assertEquals(Endpoint("pc.local", 7953, "x"), Endpoint.parse("http://pc.local:7953?t=x"))
        assertEquals(Endpoint("pc.local", 80, "x"), Endpoint.parse("http://pc.local/?t=x"))
        assertEquals(Endpoint("fe80::1", 7953, "x"), Endpoint.parse("http://[fe80::1]:7953/?t=x"))
        assertEquals(Endpoint("pc", 7953, "a b/c"), Endpoint.parse("http://pc:7953/?t=a+b%2Fc"))
    }

    @Test
    fun rejectsOtherCodes() {
        assertNull(Endpoint.parse("https://example.com/?t=x"))
        assertNull(Endpoint.parse("WIFI:S:home;T:WPA;P:secret;;"))
        assertNull(Endpoint.parse("http://192.168.0.10:7953/"))
        assertNull(Endpoint.parse("http://192.168.0.10:7953/?t="))
        assertNull(Endpoint.parse("http://192.168.0.10:99999/?t=x"))
        assertNull(Endpoint.parse("http://:7953/?t=x"))
        assertNull(Endpoint.parse("http://pc:7953/?t=%zz"))
    }

    @Test
    fun recognizesClipStudioCompanionLinks() {
        assertTrue(CompanionLink.matches(" https://companion.clip-studio.com/rc/ja-jp?s=0a1b \n"))
        assertFalse(CompanionLink.matches("http://companion.clip-studio.com/rc/ja-jp?s=0a1b"))
        assertFalse(CompanionLink.matches("https://example.com/rc/ja-jp?s=0a1b"))
        assertFalse(CompanionLink.matches("https://companion.clip-studio.com/rc ja-jp"))
    }
}
