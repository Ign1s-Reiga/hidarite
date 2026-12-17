package net.reiga7953.hidarite

import net.reiga7953.hidarite.gesture.GestureConfig
import net.reiga7953.hidarite.layout.AdjustTarget
import net.reiga7953.hidarite.layout.Axis
import net.reiga7953.hidarite.layout.ButtonMode
import net.reiga7953.hidarite.layout.ButtonSpec
import net.reiga7953.hidarite.layout.DragBinding
import net.reiga7953.hidarite.layout.KnobBinding
import net.reiga7953.hidarite.layout.Layout
import net.reiga7953.hidarite.layout.StripBinding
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
    fun quickAccessButtonSendsItemNameWithFallbackKey() {
        val out = mutableListOf<String>()
        val quickLayout = layout.copy(buttons = listOf(ButtonSpec("ペン", "p", quickAccess = "Gペン")))
        Controller(quickLayout, GestureConfig()) { out += it }.apply {
            buttonDown(0)
            buttonUp(0)
        }
        assertEquals(listOf("quick p Gペン"), out)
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
        controller.knobBegin(0, at(0f).first, at(0f).second)
        controller.knobMove(0, 1f, 1f) // 中心付近は無視
        controller.knobMove(0, at(20f).first, at(20f).second) // +20 → ] 1 回、5 残る
        controller.knobMove(0, at(40f).first, at(40f).second) // +20 → 25 → ] 1 回、10 残る
        controller.knobMove(0, at(-10f).first, at(-10f).second) // -50 → -40 → [ 2 回、-10 残る
        controller.knobEnd(0)

        assertEquals(listOf("key tap ]", "key tap ]", "key tap [", "key tap ["), out)
        assertTrue(abs(controller.knobAngleDeg(0) - (-10f)) < 0.01f, "angle = ${controller.knobAngleDeg(0)}")
    }

    @Test
    fun adjustKnobsSendValuesWithFallbackKeys() {
        val knobLayout = layout.copy(
            knob = KnobBinding("ブラシサイズ", stepDeg = 15f, positive = "]", negative = "[", adjust = AdjustTarget.BRUSH_SIZE),
            secondKnob = KnobBinding("不透明度", stepDeg = 15f, positive = "", negative = "", adjust = AdjustTarget.OPACITY),
        )
        fun at(deg: Float): Pair<Float, Float> {
            val rad = deg * PI.toFloat() / 180f
            return Pair(50f * cos(rad), 50f * sin(rad))
        }

        val out = mutableListOf<String>()
        val controller = Controller(knobLayout, GestureConfig()) { out += it }
        assertEquals(listOf("ブラシサイズ", "不透明度"), controller.knobs.map { it.label })
        controller.knobBegin(0, at(0f).first, at(0f).second)
        controller.knobMove(0, at(20f).first, at(20f).second)
        controller.knobEnd(0)
        // 2 つ目のつまみは 1 つ目と別に数える
        controller.knobBegin(1, at(90f).first, at(90f).second)
        controller.knobMove(1, at(70f).first, at(70f).second)
        controller.knobEnd(1)

        assertEquals(listOf("adjust size 1 ]", "adjust opacity -1"), out)
        assertTrue(abs(controller.knobAngleDeg(1) - (-20f)) < 0.01f)
    }

    @Test
    fun stripIsQuantizedIntoKeyTaps() {
        val stripLayout = layout.copy(strip = StripBinding("レイヤー", stepPx = 20f, up = "alt+]", down = "alt+["))
        val out = mutableListOf<String>()
        val controller = Controller(stripLayout, GestureConfig()) { out += it }
        controller.stripBegin(100f)
        controller.stripMove(75f) // 上へ 25 → 上 1 回、5 残る
        controller.stripMove(60f) // 上へ 15 → 20 → 上 1 回、0 残る
        controller.stripMove(105f) // 下へ 45 → 下 2 回、-5 残る
        controller.stripEnd()
        controller.stripMove(0f) // 離したあとは無視

        assertEquals(listOf("key tap alt+]", "key tap alt+]", "key tap alt+[", "key tap alt+["), out)
        assertTrue(abs(controller.stripOffset - 5f) < 0.01f, "offset = ${controller.stripOffset}")
    }

    /** 2 本指を、中心 (150, 150)・半径 50 の円の上で from 度から to 度まで 1 度ずつ回す。 */
    private fun Controller.twist(from: Int, to: Int) {
        fun at(deg: Int): Pair<Float, Float> {
            val rad = deg * PI.toFloat() / 180f
            return Pair(150f + 50f * cos(rad), 150f + 50f * sin(rad))
        }
        pointerDown(1, at(from + 180).first, at(from + 180).second, 0)
        pointerDown(2, at(from).first, at(from).second, 0)
        var t = 0L
        val angles = if (to >= from) from..to else from downTo to
        for (deg in angles) {
            t += 16
            pointerMove(1, at(deg + 180).first, at(deg + 180).second, t)
            pointerMove(2, at(deg).first, at(deg).second, t)
        }
        pointerUp(1, t + 16)
        pointerUp(2, t + 16)
    }

    @Test
    fun rotationIsQuantizedByClientSetting() {
        val out = mutableListOf<String>()
        val controller = Controller(layout, GestureConfig(lockToDominant = true)) { out += it }
        controller.settings = ClientSettings(touchGestures = false)

        // 既定（15 度）: 6 度の遊びのあとに 54 度 → 3 回
        controller.twist(0, 60)
        assertEquals(List(3) { "rot cw" }, out.filter { it.startsWith("rot") })

        // 30 度に変えると、同じ 60 度でも 1 回
        out.clear()
        controller.settings = ClientSettings(rotateStepDeg = 30f, touchGestures = false)
        controller.twist(0, -60)
        assertEquals(listOf("rot ccw"), out.filter { it.startsWith("rot") })
    }

    @Test
    fun settingsAreClampedToRange() {
        val controller = Controller(layout, GestureConfig()) {}
        controller.settings = ClientSettings(rotateStepDeg = 0.1f, panSpeed = 0.01f)
        assertEquals(ClientSettings.MIN_ROTATE_STEP_DEG, controller.settings.rotateStepDeg)
        assertEquals(ClientSettings.MIN_PAN_SPEED, controller.settings.panSpeed)
        controller.settings = ClientSettings(rotateStepDeg = 500f, panSpeed = 100f)
        assertEquals(ClientSettings.MAX_ROTATE_STEP_DEG, controller.settings.rotateStepDeg)
        assertEquals(ClientSettings.MAX_PAN_SPEED, controller.settings.panSpeed)
    }

    @Test
    fun twoFingerSlideSendsScaledPanAndEnd() {
        val out = mutableListOf<String>()
        val controller = Controller(layout, GestureConfig()) { out += it }
        controller.settings = ClientSettings(panSpeed = 2f, touchGestures = false)

        controller.pointerDown(1, 100f, 100f, 0)
        controller.pointerDown(2, 200f, 100f, 0)
        // 2 本とも右へ 3 ポイントずつ、合計 60 ポイント
        for (i in 1..20) {
            controller.pointerMove(1, 100f + i * 3f, 100f, i * 16L)
            controller.pointerMove(2, 200f + i * 3f, 100f, i * 16L)
        }
        controller.pointerUp(1, 400)
        controller.pointerUp(2, 400)

        val pans = out.filter { it.startsWith("pan ") && it != "pan end" }
        assertTrue(pans.isNotEmpty())
        assertTrue(out.none { it.startsWith("zoom") || it.startsWith("rot") })
        val totalX = pans.sumOf { it.split(' ')[1].toDouble() }
        // 遊び（約 10 ポイント）を除いた約 48 ポイントの 2 倍
        assertTrue(totalX in 80.0..110.0, "totalX = $totalX")
        assertEquals("pan end", out.last())
    }

    @Test
    fun touchModeSendsRotationWithoutSteps() {
        val out = mutableListOf<String>()
        val controller = Controller(layout, GestureConfig(lockToDominant = true)) { out += it }
        controller.settings = ClientSettings(touchGestures = true)

        controller.twist(0, 60)

        assertTrue(out.none { it.startsWith("rot") || it.startsWith("zoom") || it.startsWith("pan") }, "$out")
        val touches = out.filter { it.startsWith("touch ") && it != "touch end" }
        val totalRotation = touches.sumOf { it.split(' ')[2].toDouble() }
        // 遊び（6 度）を除いた約 54 度が、刻まれずにそのまま届く
        assertTrue(totalRotation in 45.0..60.0, "totalRotation = $totalRotation")
        assertEquals("touch end", out.last())
    }

    @Test
    fun touchModeSendsZoomAndPanTogether() {
        val out = mutableListOf<String>()
        val controller = Controller(layout, GestureConfig()) { out += it }
        controller.settings = ClientSettings(panSpeed = 1f, touchGestures = true)

        controller.pointerDown(1, 100f, 100f, 0)
        controller.pointerDown(2, 200f, 100f, 0)
        // 指を広げながら右へ動かす（ショートカットのときは移動か拡大のどちらかに絞られる操作）
        for (i in 1..20) {
            controller.pointerMove(1, 100f + i * 1f, 100f, i * 16L)
            controller.pointerMove(2, 200f + i * 5f, 100f, i * 16L)
        }
        controller.pointerUp(1, 400)
        controller.pointerUp(2, 400)

        val touches = out.filter { it.startsWith("touch ") && it != "touch end" }.map { line ->
            line.split(' ').drop(1).map { it.toDouble() }
        }
        val totalScale = touches.fold(1.0) { acc, v -> acc * v[0] }
        val totalX = touches.sumOf { it[2] }
        assertTrue(totalScale > 1.3, "totalScale = $totalScale")
        assertTrue(totalX > 30.0, "totalX = $totalX")
        assertEquals("touch end", out.last())
    }

    @Test
    fun applyLayoutReleasesHeldKeysOfOldLayout() {
        val out = mutableListOf<String>()
        val controller = Controller(layout, GestureConfig()) { out += it }
        val holdIndex = layout.buttons.indexOfFirst { it.mode == ButtonMode.HOLD }
        controller.buttonDown(holdIndex)
        val next = layout.copy(buttons = listOf(ButtonSpec("ペン", "p")))

        controller.applyLayout(next)
        controller.applyLayout(next) // 同じなら何もしない
        controller.buttonUp(holdIndex) // 新しい割り当てには無いボタン

        val held = layout.buttons[holdIndex].chord
        assertEquals(listOf("key down $held", "key up $held"), out)
        assertEquals(next, controller.layout)
    }
}
