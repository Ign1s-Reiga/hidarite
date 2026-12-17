package net.reiga7953.hidarite.receiver

import net.reiga7953.hidarite.receiver.input.TouchArea
import net.reiga7953.hidarite.receiver.input.TouchContact
import net.reiga7953.hidarite.receiver.input.TouchPhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VirtualFingersTest {
    private val screen = TouchArea(1000, 500, 0, 0, 1920, 1080)

    private fun List<TouchContact>.text() = joinToString(";") { "${it.phase.name.lowercase()}@${it.x},${it.y}" }

    @Test
    fun beginPlacesFingersSideBySideAroundAnchor() {
        val fingers = VirtualFingers(radius = 100.0)
        assertEquals("down@900,500;down@1100,500", fingers.begin(screen).text())
        assertTrue(fingers.active)
    }

    @Test
    fun beginNearEdgeShiftsFingersInside() {
        val fingers = VirtualFingers(radius = 100.0, margin = 4)
        val contacts = fingers.begin(screen.copy(anchorX = 10, anchorY = 1079))
        // 端から 4 + 100 に、動かせる余裕の 200 を足した位置まで真ん中を寄せる
        assertEquals("down@204,775;down@404,775", contacts.text())
    }

    @Test
    fun movingTowardNearEdgeDoesNotRegripEveryTime() {
        // ペンが左端のすぐそばにあっても、左へ動かすたびに置き直しになったりしない
        val fingers = VirtualFingers(radius = 100.0)
        fingers.begin(screen.copy(anchorX = 10))
        val frames = (1..60).flatMap { fingers.move(1.0, 0.0, -5.0, 0.0) }
        assertEquals(1, frames.count { it.first().phase == TouchPhase.DOWN })
        assertEquals(59, frames.count { it.first().phase == TouchPhase.MOVE })
    }

    @Test
    fun rotationTurnsFingersClockwise() {
        val fingers = VirtualFingers(radius = 100.0)
        fingers.begin(screen)
        // 画面は y が下向きなので、時計回りに 90 度回すと左の指が上に来る
        val frames = fingers.move(1.0, 90.0, 0.0, 0.0)
        assertEquals(listOf("move@1000,400;move@1000,600"), frames.map { it.text() })
    }

    @Test
    fun tooWideRegripsFingers() {
        val fingers = VirtualFingers(radius = 100.0, maxRadius = 300.0)
        fingers.begin(screen)
        fingers.move(2.0, 0.0, 0.0, 0.0) // 半径 200
        val frames = fingers.move(2.0, 0.0, 0.0, 0.0) // 半径 400 は広すぎる → 置き直す
        assertEquals(
            listOf("up@800,500;up@1200,500", "down@900,500;down@1100,500"),
            frames.map { it.text() },
        )
    }

    @Test
    fun leavingScreenRegripsFingers() {
        val fingers = VirtualFingers(radius = 100.0)
        fingers.begin(screen)
        fingers.move(1.0, 0.0, 700.0, 0.0) // 右の指が 1800
        val frames = fingers.move(1.0, 0.0, 200.0, 0.0) // 右の指が 2000 で画面の外 → 置き直す
        assertEquals(2, frames.size)
        assertEquals("up@1600,500;up@1800,500", frames[0].text())
        // はみ出した分と、動かせる余裕の 200 だけ内側へ寄せる
        assertEquals("down@1515,500;down@1715,500", frames[1].text())
    }

    @Test
    fun regripKeepsAngle() {
        val fingers = VirtualFingers(radius = 100.0)
        fingers.begin(screen)
        fingers.move(1.0, 90.0, 0.0, 0.0) // 縦に並ぶ
        val frames = fingers.move(1.0, 0.0, 0.0, 500.0) // 下の指が画面の外 → 置き直す
        assertEquals("up@1000,400;up@1000,600", frames[0].text())
        // 縦に並んだまま、内側へ寄せて置く
        assertEquals("down@1000,675;down@1000,875", frames[1].text())
    }

    @Test
    fun endLiftsFingersOnce() {
        val fingers = VirtualFingers(radius = 100.0)
        fingers.begin(screen)
        assertEquals("up@900,500;up@1100,500", fingers.end().text())
        assertFalse(fingers.active)
        assertTrue(fingers.end().isEmpty())
        assertTrue(fingers.move(1.0, 0.0, 1.0, 1.0).isEmpty())
        assertTrue(fingers.begin(screen).all { it.phase == TouchPhase.DOWN })
    }
}
