package net.reiga7953.hidarite.receiver

import net.reiga7953.hidarite.ClientSettings
import net.reiga7953.hidarite.Controller
import net.reiga7953.hidarite.gesture.GestureConfig
import net.reiga7953.hidarite.layout.Layouts
import net.reiga7953.hidarite.protocol.Message
import net.reiga7953.hidarite.receiver.input.InputSink
import net.reiga7953.hidarite.receiver.input.TouchArea
import net.reiga7953.hidarite.receiver.input.TouchContact
import net.reiga7953.hidarite.receiver.input.TouchPhase
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertTrue

/** iPad の 2 本指の操作から PC の疑似の指までを通して、回転の向きが変わらないことを確かめる。 */
class GestureToFingersTest {
    private class FrameSink : InputSink {
        val frames = mutableListOf<List<TouchContact>>()
        override fun keyDown(vk: Int) {}
        override fun keyUp(vk: Int) {}
        override fun wheel(delta: Int, horizontal: Boolean) {}
        override fun beginDrag() = false
        override fun dragBy(dx: Double, dy: Double) {}
        override fun endDrag() {}
        override fun touchArea() = TouchArea(960, 540, 0, 0, 1920, 1040)
        override fun touch(contacts: List<TouchContact>) { frames += contacts }
    }

    private fun fingersFor(gesture: Controller.() -> Unit): List<List<TouchContact>> {
        val lines = mutableListOf<String>()
        val controller = Controller(Layouts.standard, GestureConfig()) { lines += it }
        controller.settings = ClientSettings(touchGestures = true)
        controller.gesture()
        val sink = FrameSink()
        val translator = Translator(Profile(), sink)
        lines.mapNotNull(Message::decode).forEach(translator::handle)
        return sink.frames
    }

    /** iPad の上で 2 本の指を、時計回りに 2 度ずつ合計 [degrees] 度まわしながら、左へ [panPt] 動かす。 */
    private fun Controller.twist(degrees: Int, panPt: Float) {
        pointerDown(1, 300f, 400f, 0)
        pointerDown(2, 500f, 400f, 0)
        val steps = degrees / 2
        for (i in 1..steps) {
            val rad = i * 2 * PI / 180
            val cx = 400.0 - panPt * i / steps
            pointerMove(1, (cx - 100 * cos(rad)).toFloat(), (400 - 100 * sin(rad)).toFloat(), i * 16L)
            pointerMove(2, (cx + 100 * cos(rad)).toFloat(), (400 + 100 * sin(rad)).toFloat(), i * 16L)
        }
        pointerUp(1, steps * 16L + 16)
        pointerUp(2, steps * 16L + 16)
    }

    // 置いている指の向き（指 0 から指 1 へ、時計回りが正）。離すフレームは除く
    private fun angles(frames: List<List<TouchContact>>): List<Double> =
        frames.filter { it.first().phase != TouchPhase.UP }.map { atan2((it[1].y - it[0].y).toDouble(), (it[1].x - it[0].x).toDouble()) * 180 / PI }

    // iPad では指を 1 本ずつ動かすので、回しながら速く動かすと 1〜2 度の行き戻りは混ざる。それより大きく戻らないこと
    private fun assertNeverTurnsBack(angles: List<Double>) {
        angles.zipWithNext().forEach { (a, b) ->
            val delta = (b - a + 540) % 360 - 180
            assertTrue(delta > -5.0, "反時計回りに戻った: $a → $b")
        }
    }

    @Test
    fun clockwiseOnIpadTurnsFingersClockwise() {
        val angles = angles(fingersFor { twist(90, 0f) })
        // 回り始めの遊び（6 度）の分だけ少なくなる
        assertTrue(angles.last() in 75.0..90.0, "最後の向き: ${angles.last()}")
        assertNeverTurnsBack(angles)
    }

    @Test
    fun rotatingWhileMovingNeverTurnsBack() {
        // 移動で画面の端に届いて置き直しても、向きは戻らない
        val frames = fingersFor { twist(150, 700f) }
        assertTrue(frames.count { it.first().phase == TouchPhase.DOWN } >= 2, "置き直しが起きていない")
        assertNeverTurnsBack(angles(frames))
    }
}
