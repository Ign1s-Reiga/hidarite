package net.reiga7953.hidarite.gesture

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * 生のタッチ点からジェスチャーを判定する。Web 版と iOS 版で同じものを使う。
 *
 * 座標は画面上のポイント（y は下向きが正）、時刻はミリ秒。
 * スレッドセーフではないので、UI スレッドからだけ呼ぶこと。
 */
class GestureRecognizer(
    /** 途中で差し替えてもよい。差し替えは次の 2 本指の操作から効く。 */
    var config: GestureConfig = GestureConfig(),
    private val listener: (GestureEvent) -> Unit,
) {
    private class Pointer(val startX: Float, val startY: Float) {
        var x = startX
        var y = startY
        var prevX = startX
        var prevY = startY
    }

    private class TwoFinger(val cx: Float, val cy: Float, val distance: Float, val angleDeg: Float)

    private enum class Mode { NONE, DRAG, TRANSFORM }

    private enum class Component { ZOOM, ROTATE, PAN, ZOOM_ROTATE }

    private val pointers = LinkedHashMap<Long, Pointer>()
    private var mode = Mode.NONE

    // 1 回のセッション（最初の指が置かれてから全部の指が離れるまで）の状態
    private var sessionStartMs = 0L
    private var maxPointers = 0
    private var exceededTapSlop = false
    private var gestureStarted = false
    private var lock: Component? = null
    private var transformActive = false

    // 2 本指の基準。指の本数が変わるたびに取り直す
    private var base: TwoFinger? = null
    private var origin: TwoFinger? = null

    val activePointers: Int get() = pointers.size

    fun down(id: Long, x: Float, y: Float, timeMs: Long) {
        if (pointers.isEmpty()) {
            sessionStartMs = timeMs
            maxPointers = 0
            exceededTapSlop = false
            gestureStarted = false
            lock = null
            mode = Mode.NONE
        }
        if (mode == Mode.DRAG) {
            listener(GestureEvent.DragEnd)
            mode = Mode.NONE
        }
        pointers[id] = Pointer(x, y)
        maxPointers = max(maxPointers, pointers.size)
        resetTwoFinger()
    }

    @Suppress("UNUSED_PARAMETER")
    fun move(id: Long, x: Float, y: Float, timeMs: Long) {
        val p = pointers[id] ?: return
        p.prevX = p.x
        p.prevY = p.y
        p.x = x
        p.y = y
        if (hypot(x - p.startX, y - p.startY) > config.tapSlopPx) exceededTapSlop = true
        when (pointers.size) {
            1 -> handleOne(p)
            2 -> handleTwo()
            else -> Unit // 3 本以上はタップ判定にだけ使う
        }
    }

    fun up(id: Long, timeMs: Long) {
        pointers.remove(id) ?: return
        endTransformIfNeeded()
        if (pointers.isNotEmpty()) {
            resetTwoFinger()
            return
        }
        if (mode == Mode.DRAG) listener(GestureEvent.DragEnd)
        val isTap = !gestureStarted &&
            !exceededTapSlop &&
            timeMs - sessionStartMs <= config.tapMaxMs
        if (isTap) listener(GestureEvent.Tap(maxPointers))
        mode = Mode.NONE
    }

    fun cancel(id: Long) {
        pointers.remove(id) ?: return
        gestureStarted = true // キャンセルされたセッションはタップにしない
        endTransformIfNeeded()
        if (pointers.isNotEmpty()) {
            resetTwoFinger()
            return
        }
        if (mode == Mode.DRAG) listener(GestureEvent.DragEnd)
        mode = Mode.NONE
    }

    private fun handleOne(p: Pointer) {
        // 途中で指が増えたセッションでは 1 本指ドラッグにしない
        if (maxPointers != 1) return
        when (mode) {
            Mode.NONE -> if (hypot(p.x - p.startX, p.y - p.startY) > config.dragSlopPx) {
                // 遊びの分は捨てて、次の移動から差分を流す
                mode = Mode.DRAG
                gestureStarted = true
            }
            Mode.DRAG -> listener(GestureEvent.Drag(p.x - p.prevX, p.y - p.prevY))
            Mode.TRANSFORM -> Unit
        }
    }

    private fun handleTwo() {
        val current = twoFinger()
        val b = base
        val o = origin
        if (b == null || o == null) {
            base = current
            origin = current
            return
        }

        if (mode != Mode.TRANSFORM) {
            val zoomMag = abs(current.distance - o.distance) / config.transformSlopPx
            val panMag = hypot(current.cx - o.cx, current.cy - o.cy) / config.transformSlopPx
            val rotMag = abs(angleDelta(current.angleDeg, o.angleDeg)) / config.rotateSlopDeg
            if (max(zoomMag, max(panMag, rotMag)) < 1f) return
            mode = Mode.TRANSFORM
            gestureStarted = true
            if (config.lockToDominant) {
                lock = when {
                    zoomMag >= panMag && zoomMag >= rotMag -> Component.ZOOM
                    rotMag >= panMag -> Component.ROTATE
                    else -> Component.PAN
                }
            } else if (config.panExclusive) {
                lock = if (panMag >= max(zoomMag, rotMag)) Component.PAN else Component.ZOOM_ROTATE
            }
            // 遊びの分は捨てる
            base = current
            return
        }

        // 指がほとんど重なっていると、角度と間隔が指のわずかな揺れで大きく跳ねる（すれ違えば向きが逆になる）ので、
        // そのあいだは拡大縮小と回転を流さない
        val steady = min(current.distance, b.distance) >= max(config.minSpreadPx, 1f)
        val scale = if (steady) current.distance / b.distance else 1f
        val rotation = if (steady) angleDelta(current.angleDeg, b.angleDeg) else 0f
        val panX = current.cx - b.cx
        val panY = current.cy - b.cy
        base = current

        val event = when (lock) {
            null -> GestureEvent.Transform(scale, rotation, panX, panY)
            Component.ZOOM -> GestureEvent.Transform(scale, 0f, 0f, 0f)
            Component.ROTATE -> GestureEvent.Transform(1f, rotation, 0f, 0f)
            Component.PAN -> GestureEvent.Transform(1f, 0f, panX, panY)
            Component.ZOOM_ROTATE -> GestureEvent.Transform(scale, rotation, 0f, 0f)
        }
        transformActive = true
        listener(event)
    }

    private fun twoFinger(): TwoFinger {
        val iter = pointers.values.iterator()
        val a = iter.next()
        val c = iter.next()
        val dx = c.x - a.x
        val dy = c.y - a.y
        return TwoFinger(
            cx = (a.x + c.x) / 2f,
            cy = (a.y + c.y) / 2f,
            distance = hypot(dx, dy),
            angleDeg = (atan2(dy, dx) * 180.0 / PI).toFloat(),
        )
    }

    /** 2 本指の変形を流している途中で指が 2 本未満になったら、終わりを知らせる。 */
    private fun endTransformIfNeeded() {
        if (transformActive && pointers.size < 2) {
            transformActive = false
            listener(GestureEvent.TransformEnd)
        }
    }

    private fun resetTwoFinger() {
        base = null
        origin = null
    }
}

/** a - b を (-180, 180] に収める。 */
internal fun angleDelta(a: Float, b: Float): Float {
    var d = a - b
    while (d > 180f) d -= 360f
    while (d <= -180f) d += 360f
    return d
}
