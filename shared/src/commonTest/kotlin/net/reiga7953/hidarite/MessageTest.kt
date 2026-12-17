package net.reiga7953.hidarite

import net.reiga7953.hidarite.layout.AdjustTarget
import net.reiga7953.hidarite.protocol.KeyAction
import net.reiga7953.hidarite.protocol.Message
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MessageTest {
    @Test
    fun roundTrip() {
        val messages = listOf(
            Message.Hello(1),
            Message.Key("ctrl+shift+z", KeyAction.TAP),
            Message.Key("space", KeyAction.DOWN),
            Message.Key("space", KeyAction.UP),
            Message.Zoom(1.25),
            Message.RotateStep(clockwise = true),
            Message.RotateStep(clockwise = false),
            Message.Pan(3.0, -1.5),
            Message.PanEnd,
            Message.Touch(1.02, -0.5, 3.0, -1.5),
            Message.TouchEnd,
            Message.Adjust(AdjustTarget.BRUSH_SIZE, 2, "]"),
            Message.Adjust(AdjustTarget.OPACITY, -1),
            Message.QuickAccess("選択を解除", "ctrl+d"),
            Message.QuickAccess("ペン 2"),
            Message.SelectProfile("クリスタ （塗り）"),
            Message.SelectProfile(null),
            Message.PairCompanion("https://companion.clip-studio.com/rc/ja-jp?s=0a1b2c"),
            Message.ReleaseAll,
        )
        for (m in messages) {
            assertEquals(m, Message.decode(m.encode()), "encode: ${m.encode()}")
        }
    }

    @Test
    fun rejectsBrokenLines() {
        assertNull(Message.decode(""))
        assertNull(Message.decode("unknown 1"))
        assertNull(Message.decode("key press ctrl+z"))
        assertNull(Message.decode("key tap"))
        assertNull(Message.decode("zoom 0"))
        assertNull(Message.decode("zoom abc"))
        assertNull(Message.decode("pan 1"))
        assertNull(Message.decode("rot -2.5"))
        assertNull(Message.decode("pan end now"))
        assertNull(Message.decode("touch 1.0 0.0 1.0"))
        assertNull(Message.decode("touch 0 0 0 0"))
        assertNull(Message.decode("touch end now"))
        assertNull(Message.decode("profile select "))
        assertNull(Message.decode("profile"))
        assertNull(Message.decode("csp pair"))
        assertNull(Message.decode("adjust size 0"))
        assertNull(Message.decode("adjust color 1"))
        assertNull(Message.decode("adjust size 1 ] extra"))
        assertNull(Message.decode("quick ctrl+d"))
        assertNull(Message.decode("quick "))
        assertNull(Message.decode("csp pair a b"))
    }
}
