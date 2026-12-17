package net.reiga7953.hidarite.receiver

import net.reiga7953.hidarite.receiver.input.TouchArea
import net.reiga7953.hidarite.receiver.input.TouchContact
import net.reiga7953.hidarite.receiver.input.TouchPhase
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * PC の画面の上に置く、疑似タッチの 2 本の指。
 *
 * iPad の指の位置そのものではなく、iPad で起きた変形（拡大率・回転・移動）をこの 2 本の指に写す。
 * 指は最初、置き場所の真ん中から左右に [radius] ずつ離して置く。
 * 指の間が狭く（広く）なりすぎたり、画面の外に出そうになったりしたら、指を一度離して置き直す。
 * 置くときは画面の端から [room] だけ余分に空けて、置き直した直後にまたはみ出さないようにする。
 */
class VirtualFingers(
    private val radius: Double = DEFAULT_RADIUS,
    private val minRadius: Double = DEFAULT_MIN_RADIUS,
    private val maxRadius: Double = DEFAULT_MAX_RADIUS,
    private val margin: Int = DEFAULT_MARGIN,
    private val room: Double = DEFAULT_ROOM,
) {
    private var area: TouchArea? = null
    private var cx = 0.0
    private var cy = 0.0
    private var r = 0.0
    private var theta = 0.0
    private var last: List<TouchContact> = emptyList()

    val active: Boolean get() = area != null

    /** 指を置く。返り値はそのまま 1 回で流すこと。 */
    fun begin(area: TouchArea): List<TouchContact> {
        this.area = area
        place(area)
        return frame(TouchPhase.DOWN)
    }

    /**
     * 変形を当てる。返り値は流す順に並んだフレーム（ふだんは 1 つ、置き直すときは「離す」「置く」の 2 つ）。
     * @param rotationDeg 時計回りが正
     */
    fun move(scale: Double, rotationDeg: Double, dx: Double, dy: Double): List<List<TouchContact>> {
        val area = area ?: return emptyList()
        val nextR = r * scale
        val nextTheta = theta + rotationDeg * PI / 180.0
        val nextCx = cx + dx
        val nextCy = cy + dy
        if (nextR in minRadius..maxRadius && fits(area, nextCx, nextCy, nextR, nextTheta)) {
            cx = nextCx
            cy = nextCy
            r = nextR
            theta = nextTheta
            return listOf(frame(TouchPhase.MOVE))
        }
        // 収まらないので一度離して置き直す。この 1 回分の変形は捨てる
        val up = last.map { it.copy(phase = TouchPhase.UP) }
        place(area)
        return listOf(up, frame(TouchPhase.DOWN))
    }

    /** 指を離す。置いていなければ空。 */
    fun end(): List<TouchContact> {
        if (area == null) return emptyList()
        area = null
        val up = last.map { it.copy(phase = TouchPhase.UP) }
        last = emptyList()
        return up
    }

    private fun place(area: TouchArea) {
        r = radius
        theta = 0.0
        cx = clampCenter(area.anchorX.toDouble(), area.left, area.right)
        cy = clampCenter(area.anchorY.toDouble(), area.top, area.bottom)
    }

    /**
     * 指が端からはみ出さず、さらに [room] だけ動かせるように真ん中をずらす。置き場所が狭すぎるなら置き場所の真ん中にする。
     * 端にぴったり寄せると、端へ向かう次の 1 回でまたはみ出して、置き直しが毎回続いてしまう。
     */
    private fun clampCenter(value: Double, start: Int, end: Int): Double {
        val low = start + margin + radius + room
        val high = end - 1 - margin - radius - room
        return if (low > high) (start + end - 1) / 2.0 else value.coerceIn(low, high)
    }

    private fun fits(area: TouchArea, x: Double, y: Double, radius: Double, angle: Double): Boolean {
        val ox = radius * cos(angle)
        val oy = radius * sin(angle)
        return inside(area, x - ox, y - oy) && inside(area, x + ox, y + oy)
    }

    private fun inside(area: TouchArea, x: Double, y: Double): Boolean =
        x >= area.left + margin && x <= area.right - 1 - margin &&
            y >= area.top + margin && y <= area.bottom - 1 - margin

    private fun frame(phase: TouchPhase): List<TouchContact> {
        val ox = r * cos(theta)
        val oy = r * sin(theta)
        last = listOf(
            TouchContact(0, (cx - ox).roundToInt(), (cy - oy).roundToInt(), phase),
            TouchContact(1, (cx + ox).roundToInt(), (cy + oy).roundToInt(), phase),
        )
        return last
    }

    companion object {
        const val DEFAULT_RADIUS = 120.0
        const val DEFAULT_MIN_RADIUS = 40.0
        const val DEFAULT_MAX_RADIUS = 480.0
        const val DEFAULT_MARGIN = 4
        const val DEFAULT_ROOM = 200.0
    }
}
