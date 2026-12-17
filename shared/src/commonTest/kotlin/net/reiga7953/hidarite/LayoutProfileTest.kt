package net.reiga7953.hidarite

import net.reiga7953.hidarite.layout.ButtonSpec
import net.reiga7953.hidarite.layout.Layout
import net.reiga7953.hidarite.layout.Layouts
import net.reiga7953.hidarite.profile.LayoutProfile
import net.reiga7953.hidarite.profile.LayoutProfiles
import net.reiga7953.hidarite.protocol.CompanionState
import net.reiga7953.hidarite.protocol.ServerMessage
import net.reiga7953.hidarite.protocol.ServerMessages
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LayoutProfileTest {
    private val small = Layout(buttons = listOf(ButtonSpec("ペン", "p")))
    private val csp = LayoutProfile("クリスタ", listOf("clipstudiopaint"), small)
    private val ibis = LayoutProfile("ibis", listOf("ibisPaint"), small)
    private val common = LayoutProfile("共通", emptyList(), small)

    @Test
    fun picksByForegroundApp() {
        val profiles = listOf(csp, ibis, common)
        assertEquals(csp, LayoutProfiles.pick(profiles, "CLIPStudioPaint.exe"))
        assertEquals(ibis, LayoutProfiles.pick(profiles, "ibispaint.exe"))
        // どれにも当てはまらなければ apps が空の「共通」
        assertEquals(common, LayoutProfiles.pick(profiles, "notepad.exe"))
        assertEquals(common, LayoutProfiles.pick(profiles, null))
        // 「共通」も無ければ先頭
        assertEquals(csp, LayoutProfiles.pick(listOf(csp, ibis), "notepad.exe"))
        assertNull(LayoutProfiles.pick(emptyList(), "notepad.exe"))
    }

    @Test
    fun earlierProfileWins() {
        val sketch = LayoutProfile("クリスタ（線画）", listOf("clipstudiopaint"), Layouts.standard)
        assertEquals(sketch, LayoutProfiles.pick(listOf(sketch, csp), "clipstudiopaint.exe"))
    }

    @Test
    fun fileJsonRoundTrips() {
        val json = LayoutProfiles.toJson(LayoutProfiles.defaults)
        assertEquals(LayoutProfiles.defaults, LayoutProfiles.fromJson(json))
    }

    @Test
    fun handWrittenJsonCanOmitOptionalFields() {
        // 省略できる項目（押し方・タップ・つまみなど）を書かなくても読める
        val json = """
            [
              { "name": "最小", "layout": { "buttons": [ { "label": "ペン", "chord": "p" } ] } }
            ]
        """.trimIndent()
        assertEquals(listOf(LayoutProfile("最小", emptyList(), small)), LayoutProfiles.fromJson(json))
    }

    @Test
    fun serverMessageRoundTrips() {
        val message = ServerMessage.Profiles(listOf("クリスタ", "共通"), csp, auto = true, app = "clipstudiopaint.exe")
        val line = message.encode()
        assertEquals(true, line.startsWith("profiles {"))
        assertEquals(message, ServerMessages.decode(line))
        val status = ServerMessage.CompanionStatus(CompanionState.CONNECTED)
        assertEquals("csp {\"state\":\"CONNECTED\"}", status.encode())
        assertEquals(status, ServerMessages.decode(status.encode()))
        assertNull(ServerMessages.decode("profiles {broken"))
        assertNull(ServerMessages.decode("unknown {}"))
    }
}
