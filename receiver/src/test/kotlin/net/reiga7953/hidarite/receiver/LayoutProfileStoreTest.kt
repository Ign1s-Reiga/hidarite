package net.reiga7953.hidarite.receiver

import net.reiga7953.hidarite.layout.ButtonSpec
import net.reiga7953.hidarite.layout.Layout
import net.reiga7953.hidarite.profile.LayoutProfile
import net.reiga7953.hidarite.profile.LayoutProfiles
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LayoutProfileStoreTest {
    private val small = Layout(buttons = listOf(ButtonSpec("ペン", "p")))
    private val csp = LayoutProfile("クリスタ", listOf("clipstudiopaint"), small)
    private val common = LayoutProfile("共通", emptyList(), small)

    private fun tempFile(): File = Files.createTempDirectory("hidarite").toFile().resolve("hidarite-profiles.json")

    @Test
    fun createsDefaultsWhenMissing() {
        val file = tempFile()
        val store = LayoutProfileStore(file) {}
        assertEquals(LayoutProfiles.defaults, store.profiles)
        assertTrue(file.isFile)
        assertEquals(LayoutProfiles.defaults, LayoutProfiles.fromJson(file.readText()))
    }

    @Test
    fun readsSavedProfiles() {
        val file = tempFile().apply { writeText(LayoutProfiles.toJson(listOf(csp, common))) }
        assertEquals(listOf(csp, common), LayoutProfileStore(file) {}.profiles)
    }

    @Test
    fun brokenFileFallsBackWithoutOverwriting() {
        val file = tempFile().apply { writeText("[ { broken") }
        val logs = mutableListOf<String>()
        val store = LayoutProfileStore(file) { logs += it }
        assertEquals(LayoutProfiles.defaults, store.profiles)
        assertEquals("[ { broken", file.readText())
        assertFalse(logs.isEmpty())
    }

    @Test
    fun switcherFollowsAppUntilPinned() {
        val file = tempFile().apply { writeText(LayoutProfiles.toJson(listOf(csp, common))) }
        val switcher = LayoutProfileSwitcher(LayoutProfileStore(file) {})

        val auto = switcher.state("CLIPStudioPaint.exe")!!
        assertEquals(csp, auto.current)
        assertTrue(auto.auto)
        assertEquals(listOf("クリスタ", "共通"), auto.names)
        assertEquals(common, switcher.state("notepad.exe")!!.current)

        // 固定すると前面のアプリが変わっても動かない
        switcher.select("共通")
        val pinned = switcher.state("CLIPStudioPaint.exe")!!
        assertEquals(common, pinned.current)
        assertFalse(pinned.auto)

        // 知らない名前や null なら自動に戻る
        switcher.select("無い名前")
        assertTrue(switcher.state("CLIPStudioPaint.exe")!!.auto)
        switcher.select("共通")
        switcher.select(null)
        assertEquals(csp, switcher.state("CLIPStudioPaint.exe")!!.current)
    }

    @Test
    fun noProfilesMeansNoState() {
        val file = tempFile().apply { writeText("[]") }
        // 空のファイルなら既定のプロファイルを使う
        assertEquals(LayoutProfiles.defaults, LayoutProfileStore(file) {}.profiles)
        assertNull(LayoutProfiles.pick(emptyList(), "x"))
    }
}
