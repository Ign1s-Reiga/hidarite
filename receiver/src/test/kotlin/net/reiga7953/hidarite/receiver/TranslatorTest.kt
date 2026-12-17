package net.reiga7953.hidarite.receiver

import net.reiga7953.hidarite.layout.AdjustTarget
import net.reiga7953.hidarite.protocol.KeyAction
import net.reiga7953.hidarite.protocol.Message
import net.reiga7953.hidarite.receiver.csp.ClipStudioRemote
import net.reiga7953.hidarite.receiver.input.InputSink
import net.reiga7953.hidarite.receiver.input.TouchArea
import net.reiga7953.hidarite.receiver.input.TouchContact
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TranslatorTest {
    private class RecordingSink : InputSink {
        val events = mutableListOf<String>()
        override fun keyDown(vk: Int) { events += "down:%02X".format(vk) }
        override fun keyUp(vk: Int) { events += "up:%02X".format(vk) }
        override fun wheel(delta: Int, horizontal: Boolean) { events += "wheel:${if (horizontal) "h" else "v"}:$delta" }
        var allowDrag = true
        override fun beginDrag(): Boolean { events += "dragBegin"; return allowDrag }
        override fun dragBy(dx: Double, dy: Double) { events += "drag:${dx.toInt()},${dy.toInt()}" }
        override fun endDrag() { events += "dragEnd" }
        var area: TouchArea? = TouchArea(1000, 500, 0, 0, 1920, 1080)
        override fun touchArea(): TouchArea? { events += "touchArea"; return area }
        var touchable = true
        override fun canTouch(contacts: List<TouchContact>) = touchable
        override fun touch(contacts: List<TouchContact>) {
            events += "touch:" + contacts.joinToString(";") { "${it.id}${it.phase.name.lowercase()}@${it.x},${it.y}" }
        }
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

    @Test
    fun panDragsWithHandToolKey() {
        val events = run(
            Profile(),
            Message.Pan(10.0, 0.0),
            Message.Pan(5.0, 5.0),
            Message.PanEnd,
        )
        assertEquals(listOf("down:20", "dragBegin", "drag:10,0", "drag:5,5", "dragEnd", "up:20"), events)
    }

    @Test
    fun panKeepsSpaceHeldByButton() {
        // 「手のひら」ボタンで Space を押している間に 2 本指で動かしても、Space は離さない
        val events = run(
            Profile(),
            Message.Key("space", KeyAction.DOWN),
            Message.Pan(10.0, 0.0),
            Message.PanEnd,
        )
        assertEquals(listOf("down:20", "dragBegin", "drag:10,0", "dragEnd"), events)
    }

    @Test
    fun releaseAllEndsDrag() {
        val events = run(Profile(), Message.Pan(10.0, 0.0), Message.ReleaseAll)
        assertEquals(listOf("down:20", "dragBegin", "drag:10,0", "dragEnd", "up:20"), events)
    }

    @Test
    fun blockedDragIsSkippedUntilPanEnd() {
        val sink = RecordingSink().apply { allowDrag = false }
        val translator = Translator(Profile(), sink)
        translator.handle(Message.Pan(10.0, 0.0))
        translator.handle(Message.Pan(10.0, 0.0))
        translator.handle(Message.PanEnd)
        assertEquals(listOf("down:20", "dragBegin", "up:20"), sink.events)
    }

    @Test
    fun touchPlacesFingersAroundCursorAndFollowsGesture() {
        val events = run(
            Profile(),
            Message.Touch(1.0, 0.0, 10.0, 0.0),
            Message.Touch(2.0, 0.0, 0.0, 0.0),
            Message.TouchEnd,
        )
        assertEquals(
            listOf(
                "touchArea",
                "touch:0down@880,500;1down@1120,500",
                "touch:0move@890,500;1move@1130,500",
                "touch:0move@770,500;1move@1250,500",
                "touch:0up@770,500;1up@1250,500",
            ),
            events,
        )
    }

    @Test
    fun blockedTouchIsSkippedUntilTouchEnd() {
        val sink = RecordingSink().apply { area = null }
        val translator = Translator(Profile(), sink)
        translator.handle(Message.Touch(1.1, 0.0, 0.0, 0.0))
        translator.handle(Message.Touch(1.1, 0.0, 0.0, 0.0))
        translator.handle(Message.TouchEnd)
        assertEquals(listOf("touchArea"), sink.events)
    }

    @Test
    fun touchOverAnotherWindowIsSkippedUntilTouchEnd() {
        val sink = RecordingSink().apply { touchable = false }
        val logs = mutableListOf<String>()
        val translator = Translator(Profile(), sink) { logs += it }
        translator.handle(Message.Touch(1.1, 0.0, 0.0, 0.0))
        translator.handle(Message.Touch(1.1, 0.0, 0.0, 0.0))
        translator.handle(Message.TouchEnd)
        // 指は置かず、離すフレームも流さない
        assertEquals(listOf("touchArea"), sink.events)
        assertEquals(1, logs.size)
    }

    @Test
    fun adjustFallsBackToKeysWhenClipStudioIsNotReachable() {
        val events = run(Profile(), Message.Adjust(AdjustTarget.BRUSH_SIZE, -2, "["), Message.Adjust(AdjustTarget.OPACITY, 1))
        // [ を 2 回。代わりのキーが無ければ何も送らない
        assertEquals(listOf("down:DB", "up:DB", "down:DB", "up:DB"), events)
    }

    @Test
    fun adjustGoesToClipStudioWhenReachable() {
        val asked = mutableListOf<String>()
        val remote = object : ClipStudioRemote {
            override fun adjust(target: AdjustTarget, steps: Int): Boolean {
                asked += "${target.wire} $steps"
                return true
            }

            override fun quickAccess(name: String): Boolean {
                asked += "quick $name"
                return true
            }
        }
        val sink = RecordingSink()
        val translator = Translator({ Profile() }, sink, remote = remote)
        translator.handle(Message.Adjust(AdjustTarget.BRUSH_SIZE, 1, "]"))
        translator.handle(Message.QuickAccess("Gペン", "p"))
        assertEquals(listOf("size 1", "quick Gペン"), asked)
        assertEquals(emptyList(), sink.events)
    }

    @Test
    fun quickAccessFallsBackToKeyWhenClipStudioIsNotReachable() {
        val events = run(Profile(), Message.QuickAccess("Gペン", "p"), Message.QuickAccess("色"))
        assertEquals(listOf("down:50", "up:50"), events)
    }

    @Test
    fun releaseAllLiftsTouch() {
        val events = run(Profile(), Message.Touch(1.0, 0.0, 0.0, 0.0), Message.ReleaseAll)
        assertEquals("touch:0up@880,500;1up@1120,500", events.last())
    }
}
