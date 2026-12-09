package net.reiga7953.hidarite

import net.reiga7953.hidarite.gesture.GestureConfig
import net.reiga7953.hidarite.layout.Axis
import net.reiga7953.hidarite.layout.ButtonMode
import net.reiga7953.hidarite.layout.ButtonSpec
import net.reiga7953.hidarite.layout.DragBinding
import net.reiga7953.hidarite.layout.KnobBinding
import net.reiga7953.hidarite.layout.Layout
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ControllerTest {
    private val layout = Layout(
        buttons = listOf(
            ButtonSpec("取り消し", "ctrl+z"),
            ButtonSpec("スポイト", "alt", ButtonMode.HOLD),
        ),
        tapBindings = mapOf(2 to "ctrl+z"),
        drag = DragBinding(Axis.HORIZONTAL, stepPx = 10f, positive = "]", negative = "["),
    )

    private fun run(block: Controller.() -> Unit): List<String> {
        val out = mutableListOf<String>()
        Controller(layout, GestureConfig()) { out += it }.block()
        return out
    }

    @Test
    fun tapAndHoldButtons() {
        val lines = run {
            buttonDown(0)
            buttonUp(0)
            buttonDown(1)
            buttonDown(1) // 二重押しは無視
            buttonUp(1)
            buttonUp(1)
        }
        assertEquals(listOf("key tap ctrl+z", "key down alt", "key up alt"), lines)
    }

    @Test
    fun twoFingerTapSendsBoundChord() {
        val lines = run {
            pointerDown(1, 0f, 0f, 0)
            pointerDown(2, 100f, 0f, 5)
            pointerUp(1, 50)
            pointerUp(2, 60)
        }
        assertEquals(listOf("key tap ctrl+z"), lines)
    }

    @Test
    fun dragIsQuantizedIntoKeyTaps() {
        val lines = run {
            pointerDown(1, 0f, 0f, 0)
            pointerMove(1, 20f, 0f, 10) // ドラッグ開始
            pointerMove(1, 45f, 0f, 20) // +25 → ] を 2 回、5 残る
            pointerMove(1, 20f, 0f, 30) // -25 → 残り -20 → [ を 2 回
            pointerUp(1, 40)
        }
        assertEquals(listOf("key tap ]", "key tap ]", "key tap [", "key tap ["), lines)
    }

    @Test
    fun knobIsQuantizedIntoKeyTaps() {
        val knobLayout = layout.copy(knob = KnobBinding("ブラシサイズ", stepDeg = 15f, positive = "]", negative = "["))
        fun at(deg: Float): Pair<Float, Float> {
            val rad = deg * PI.toFloat() / 180f
            return Pair(50f * cos(rad), 50f * sin(rad))
        }

        val out = mutableListOf<String>()
        val controller = Controller(knobLayout, GestureConfig()) { out += it }
        controller.knobBegin(at(0f).first, at(0f).second)
        controller.knobMove(1f, 1f) // 中心付近は無視
        controller.knobMove(at(20f).first, at(20f).second) // +20 → ] 1 回、5 残る
        controller.knobMove(at(40f).first, at(40f).second) // +20 → 25 → ] 1 回、10 残る
        controller.knobMove(at(-10f).first, at(-10f).second) // -50 → -40 → [ 2 回、-10 残る
        controller.knobEnd()

        assertEquals(listOf("key tap ]", "key tap ]", "key tap [", "key tap ["), out)
        assertTrue(abs(controller.knobAngleDeg - (-10f)) < 0.01f, "angle = ${controller.knobAngleDeg}")
    }
}
