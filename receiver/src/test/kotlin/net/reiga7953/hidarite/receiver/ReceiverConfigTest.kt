package net.reiga7953.hidarite.receiver

import java.io.StringReader
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals

class ReceiverConfigTest {
    private fun parse(text: String): ReceiverConfig {
        val props = Properties()
        props.load(StringReader(text.trimIndent()))
        return ReceiverConfig.fromProperties(props, token = "t")
    }

    @Test
    fun builtInProfilesPerApp() {
        val config = parse("")
        assertEquals(listOf("clipstudiopaint", "ibispaint"), config.targetApps)
        assertEquals(RotateMode.KEYS, config.profileFor("clipstudiopaint").rotateMode)
        assertEquals(RotateMode.SHIFT_WHEEL, config.profileFor("ibispaint").rotateMode)
        assertEquals(ZoomMode.WHEEL, config.profileFor("ibispaint").zoomMode)
    }

    @Test
    fun prefixedKeysOverrideOnlyThatApp() {
        val config = parse(
            """
            ibispaint.rotate.invert=true
            clipstudiopaint.rotate.stepDeg=30
            zoom.mode=keys
            """,
        )
        assertEquals(true, config.profileFor("ibispaint").invertRotate)
        assertEquals(30.0, config.profileFor("clipstudiopaint").rotateStepDeg)
        // 頭に何も付けない設定は、アプリごとの設定には効かない
        assertEquals(ZoomMode.CTRL_WHEEL, config.profileFor("clipstudiopaint").zoomMode)
        assertEquals(ZoomMode.KEYS, config.profileFor(null).zoomMode)
    }

    @Test
    fun emptyTargetAppsMeansEveryApp() {
        val config = parse("target.apps=")
        assertEquals(emptyList(), config.targetApps)
    }
}
