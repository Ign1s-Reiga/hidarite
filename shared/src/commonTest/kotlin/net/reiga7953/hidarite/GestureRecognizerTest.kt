package net.reiga7953.hidarite

import net.reiga7953.hidarite.gesture.GestureConfig
import net.reiga7953.hidarite.gesture.GestureEvent
import net.reiga7953.hidarite.gesture.GestureRecognizer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GestureRecognizerTest {
    private fun record(
        config: GestureConfig = GestureConfig(),
        block: GestureRecognizer.() -> Unit,
    ): List<GestureEvent> {
        val out = mutableListOf<GestureEvent>()
        GestureRecognizer(config) { out += it }.block()
        return out
    }

    @Test
    fun twoFingerTap() {
        val events = record {
            down(1, 100f, 100f, 0)
            down(2, 200f, 100f, 10)
            up(1, 80)
            up(2, 90)
        }
        assertEquals(listOf<GestureEvent>(GestureEvent.Tap(2)), events)
    }

    @Test
    fun slowTapIsIgnored() {
        val events = record {
            down(1, 100f, 100f, 0)
            down(2, 200f, 100f, 10)
            up(1, 900)
            up(2, 910)
        }
        assertEquals(emptyList(), events)
    }

    @Test
    fun twoFingerSlideOnlyPans() {
        val events = record {
            down(1, 100f, 100f, 0)
            down(2, 200f, 100f, 0)
            for (i in 1..10) {
                // 平行に右下へ。少しだけ指の間隔も変える
                move(1, 100f + i * 6f, 100f + i * 3f, i * 16L)
                move(2, 200f + i * 6f + i * 0.3f, 100f + i * 3f, i * 16L)
            }
            up(1, 200)
            up(2, 200)
        }
        val transforms = events.filterIsInstance<GestureEvent.Transform>()
        assertTrue(transforms.isNotEmpty())
        assertTrue(transforms.all { it.scale == 1f && it.rotationDeg == 0f })
        assertTrue(transforms.sumOf { it.panX.toDouble() } > 40.0)
        assertEquals(GestureEvent.TransformEnd, events.last())
    }

    @Test
    fun pinchOutZoomsIn() {
        val events = record {
            down(1, 100f, 100f, 0)
            down(2, 200f, 100f, 0)
            for (i in 1..10) {
                move(1, 100f - i * 5f, 100f, i * 16L)
                move(2, 200f + i * 5f, 100f, i * 16L)
            }
            up(1, 200)
            up(2, 200)
        }
        val transforms = events.filterIsInstance<GestureEvent.Transform>()
        val totalScale = transforms.fold(1f) { acc, e -> acc * e.scale }
        assertTrue(totalScale > 1.3f, "scale = $totalScale")
        assertTrue(events.none { it is GestureEvent.Tap })
    }

    @Test
    fun clockwiseRotationIsPositive() {
        val cx = 150f
        val cy = 150f
        val r = 50f
        fun at(deg: Float): Pair<Float, Float> {
            val rad = deg * PI.toFloat() / 180f
            return Pair(cx + r * cos(rad), cy + r * sin(rad))
        }
        val events = record {
            down(1, at(180f).first, at(180f).second, 0)
            down(2, at(0f).first, at(0f).second, 0)
            for (i in 1..30) {
                val deg = i.toFloat()
                val p1 = at(180f + deg)
                val p2 = at(deg)
                move(1, p1.first, p1.second, i * 16L)
                move(2, p2.first, p2.second, i * 16L)
            }
            up(1, 600)
            up(2, 600)
        }
        val totalRotation = events.filterIsInstance<GestureEvent.Transform>().sumOf { it.rotationDeg.toDouble() }
        // y が下向きの座標系なので、角度が増える向き = 時計回り
        assertTrue(totalRotation > 15.0, "rotation = $totalRotation")
    }

    @Test
    fun lockToDominantSuppressesRotationWhilePinching() {
        val events = record(GestureConfig(lockToDominant = true)) {
            down(1, 100f, 100f, 0)
            down(2, 200f, 100f, 0)
            for (i in 1..10) {
                // 広げつつ、少しだけ傾ける
                move(1, 100f - i * 5f, 100f + i * 0.5f, i * 16L)
                move(2, 200f + i * 5f, 100f - i * 0.5f, i * 16L)
            }
            up(1, 200)
            up(2, 200)
        }
        val transforms = events.filterIsInstance<GestureEvent.Transform>()
        assertTrue(transforms.isNotEmpty())
        assertTrue(transforms.all { it.rotationDeg == 0f && it.panX == 0f && it.panY == 0f })
    }

    @Test
    fun oneFingerDrag() {
        val events = record {
            down(1, 0f, 0f, 0)
            move(1, 5f, 0f, 10) // 遊びの中
            move(1, 20f, 0f, 20) // ここでドラッグ開始（差分は捨てる）
            move(1, 30f, 0f, 30)
            move(1, 45f, 0f, 40)
            up(1, 50)
        }
        val drags = events.filterIsInstance<GestureEvent.Drag>()
        assertEquals(25f, drags.sumOf { it.dx.toDouble() }.toFloat())
        assertEquals(GestureEvent.DragEnd, events.last())
        assertTrue(events.none { it is GestureEvent.Tap })
    }

    @Test
    fun overlappingFingersDoNotSpinOrZoom() {
        // ピンチで指をほぼくっつけてからすれ違わせても、回転や拡大縮小が跳ねない
        val events = record(GestureConfig(panExclusive = false)) {
            down(1, 400f, 400f, 0)
            down(2, 600f, 400f, 0)
            for (i in 1..40) {
                move(1, 400f + i * 4.9f, 400f + i * 0.05f, i * 16L)
                move(2, 600f - i * 4.9f, 400f - i * 0.05f, i * 16L)
            }
        }
        val transforms = events.filterIsInstance<GestureEvent.Transform>()
        assertTrue(transforms.isNotEmpty())
        assertTrue(transforms.all { abs(it.rotationDeg) < 10f }, "回転: ${transforms.map { it.rotationDeg }}")
        assertTrue(transforms.all { it.scale in 0.5f..2f }, "拡大率: ${transforms.map { it.scale }}")
    }
}
