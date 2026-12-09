package net.reiga7953.hidarite.receiver

import net.reiga7953.hidarite.receiver.input.AppFilter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppFilterTest {
    private val filter = AppFilter(listOf("clipstudiopaint", " IbisPaint "))

    @Test
    fun matchesExecutableNamesIgnoringCase() {
        assertTrue(filter.allows("CLIPStudioPaint.exe"))
        assertTrue(filter.allows("ibisPaint.exe"))
        assertEquals("ibispaint", filter.match("ibisPaintX.exe"))
    }

    @Test
    fun rejectsOtherAppsAndUnknownWindows() {
        assertFalse(filter.allows("Discord.exe"))
        assertFalse(filter.allows(null))
        assertNull(filter.match("chrome.exe"))
    }

    @Test
    fun emptyTargetsAllowEverything() {
        val any = AppFilter(listOf("", " "))
        assertTrue(any.targets.isEmpty())
        assertTrue(any.allows("Discord.exe"))
        assertTrue(any.allows(null))
    }
}
