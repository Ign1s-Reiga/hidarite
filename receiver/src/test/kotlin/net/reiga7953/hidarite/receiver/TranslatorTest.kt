package net.reiga7953.hidarite.receiver

import net.reiga7953.hidarite.protocol.KeyAction
import net.reiga7953.hidarite.protocol.Message
import net.reiga7953.hidarite.receiver.input.InputSink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TranslatorTest {
    private class RecordingSink : InputSink {
        val events = mutableListOf<String>()
        override fun keyDown(vk: Int) { events += "down:%02X".format(vk) }
        override fun keyUp(vk: Int) { events += "up:%02X".format(vk) }
        override fun wheel(delta: Int, horizontal: Boolean) { events += "wheel:${if (horizontal) "h" else "v"}:$delta" }
    }

    private fun run(profile: Profile = Profile(), vararg messages: Message): List<String> {
        val sink = RecordingSink()
        val translator = Translator(profile, sink)
        messages.forEach(translator::handle)
        return sink.events
    }

    @Test
    fun tapPressesModifiersFirstAndReleasesInReverse() {
        val events = run(Profile(), Message.Key("ctrl+z", KeyAction.TAP))
        assertEquals(listOf("down:11", "down:5A", "up:5A", "up:11"), events)
    }

    @Test
    fun holdThenTapDoesNotReleaseHeldKey() {
        val events = run(
            Profile(),
            Message.Key("alt", KeyAction.DOWN),
            Message.Key("alt+e", KeyAction.TAP),
            Message.ReleaseAll,
        )
        assertEquals(listOf("down:12", "down:45", "up:45", "up:12"), events)
    }

    @Test
    fun zoomIsAccumulatedIntoCtrlWheelSteps() {
        val events = run(
            Profile(zoomStepRatio = 1.15),
            Message.Zoom(1.1), // まだ 1 段に届かない
            Message.Zoom(1.1), // 合計 1.21 → 1 段
            Message.Zoom(0.5), // 残り（約 1.05 倍）× 0.5 ≒ 0.53 倍 → 縮小方向に 4 段
        )
        val wheels = events.filter { it.startsWith("wheel") }
        assertEquals(
            listOf("wheel:v:120", "wheel:v:-120", "wheel:v:-120", "wheel:v:-120", "wheel:v:-120"),
            wheels,
        )
        assertEquals("down:11", events.first())
    }

    @Test
    fun rotationUsesConfiguredKeys() {
        val events = run(
            Profile(rotateLeft = "q", rotateRight = "w"),
            Message.RotateStep(clockwise = true),
            Message.RotateStep(clockwise = false),
            Message.RotateStep(clockwise = false),
        )
        assertEquals(listOf("down:57", "up:57", "down:51", "up:51", "down:51", "up:51"), events)
    }

    @Test
    fun keyChordParsing() {
        assertEquals(listOf(0x11, 0x10, 0x5A), KeyChord.parse("Ctrl+Shift+Z")?.keys)
        assertEquals(listOf(0xDE), KeyChord.parse("^")?.keys)
        assertEquals(listOf(0x70 + 11), KeyChord.parse("f12")?.keys)
        assertEquals(listOf(0xDE), KeyChord.parse("vk:0xDE")?.keys)
        assertNull(KeyChord.parse("ctrl+"))
        assertNull(KeyChord.parse("hyper+z"))
    }

    @Test
    fun ibisPaintRotatesWithShiftWheelAndZoomsWithPlainWheel() {
        val events = run(
            Profile.builtIn("ibispaint"),
            Message.RotateStep(clockwise = true),
            Message.RotateStep(clockwise = false),
            Message.Zoom(1.2), // 1 段
        )
        assertEquals(
            listOf("down:10", "wheel:v:-120", "up:10", "down:10", "wheel:v:120", "up:10", "wheel:v:120"),
            events,
        )
    }

    @Test
    fun profileFollowsCurrentApp() {
        val sink = RecordingSink()
        var current = Profile.builtIn("clipstudiopaint")
        val translator = Translator({ current }, sink)
        translator.handle(Message.RotateStep(clockwise = true))
        current = Profile.builtIn("ibispaint")
        translator.handle(Message.RotateStep(clockwise = true))
        assertEquals(listOf("down:DE", "up:DE", "down:10", "wheel:v:-120", "up:10"), sink.events)
    }
}
