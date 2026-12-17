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

    /** 置き直しのために離していて、次の [move] で置く。 */
    private var lifted = false

    val active: Boolean get() = area != null

    /** 指を置く。返り値はそのまま 1 回で流すこと。 */
    fun begin(area: TouchArea): List<TouchContact> {
        this.area = area
        lifted = false
        place(area)
        return frame(TouchPhase.DOWN)
    }

    /**
     * 変形を当てて、流すフレームを返す（置いていなければ空）。
     * 収まらないときは「離す」を返して置き直す場所を決めておき、次に呼ばれたときにその回の変形は使わずに「置く」を返す。
     * 離してすぐ置くと 2 つが 1 つの動きとして読まれかねないので、1 通分の間を空ける。
     * @param rotationDeg 時計回りが正
     */
    fun move(scale: Double, rotationDeg: Double, dx: Double, dy: Double): List<TouchContact> {
        val area = area ?: return emptyList()
        if (lifted) {
            lifted = false
            return frame(TouchPhase.DOWN)
        }
        val nextR = r * scale
        val nextTheta = theta + rotationDeg * PI / 180.0
        val nextCx = cx + dx
        val nextCy = cy + dy
        if (nextR in minRadius..maxRadius && fits(area, nextCx, nextCy, nextR, nextTheta)) {
            cx = nextCx
            cy = nextCy
            r = nextR
            theta = nextTheta
            return frame(TouchPhase.MOVE)
        }
        // 収まらないので一度離して置き直す
        val up = last.map { it.copy(phase = TouchPhase.UP) }
        regrip(area, nextR, nextTheta, nextCx, nextCy)
        lifted = true
        return up
    }

    /** 指を離す。置いていなければ空。 */
    fun end(): List<TouchContact> {
        if (area == null) return emptyList()
        area = null
        // 置き直しのために離しているなら、もう離してある
        val up = if (lifted) emptyList() else last.map { it.copy(phase = TouchPhase.UP) }
        lifted = false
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
     * 置き直す。角度と位置はなるべくそのままにして、はみ出した分だけ内側へ寄せる。
     * 置き直しの前後で指が大きく飛ぶと、描画ソフトが続いた 1 つの動きとして読んだときに、回転や移動が逆戻りして見える。
     */
    private fun regrip(area: TouchArea, nextR: Double, nextTheta: Double, nextCx: Double, nextCy: Double) {
        theta = nextTheta
        r = if (nextR in minRadius..maxRadius) nextR else radius
        cx = clampCenter(nextCx, area.left, area.right, r)
        cy = clampCenter(nextCy, area.top, area.bottom, r)
        if (fits(area, cx, cy, r, theta)) return
        // 広げたままでは収まらないので、最初の間隔に戻す
        r = radius
        cx = clampCenter(nextCx, area.left, area.right, r)
        cy = clampCenter(nextCy, area.top, area.bottom, r)
    }

    /**
     * 指が端からはみ出さず、さらに [room] だけ動かせるように真ん中をずらす。置き場所が狭すぎるなら置き場所の真ん中にする。
     * 端にぴったり寄せると、端へ向かう次の 1 回でまたはみ出して、置き直しが毎回続いてしまう。
     */
    private fun clampCenter(value: Double, start: Int, end: Int, r: Double = radius): Double {
        val low = start + margin + r + room
        val high = end - 1 - margin - r - room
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
