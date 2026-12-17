package net.reiga7953.hidarite

import net.reiga7953.hidarite.gesture.GestureConfig
import net.reiga7953.hidarite.gesture.GestureEvent
import net.reiga7953.hidarite.gesture.GestureRecognizer
import net.reiga7953.hidarite.gesture.angleDelta
import net.reiga7953.hidarite.layout.Axis
import net.reiga7953.hidarite.layout.ButtonMode
import net.reiga7953.hidarite.layout.ButtonSpec
import net.reiga7953.hidarite.layout.KnobBinding
import net.reiga7953.hidarite.layout.Layout
import net.reiga7953.hidarite.layout.Layouts
import net.reiga7953.hidarite.layout.StripBinding
import net.reiga7953.hidarite.protocol.CompanionLink
import net.reiga7953.hidarite.protocol.KeyAction
import net.reiga7953.hidarite.protocol.Message
import net.reiga7953.hidarite.protocol.PROTOCOL_VERSION
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * 画面からの入力（タッチ・ボタン）を受けて、PC に送る行を作る。
 * 送信そのものは呼び出し側（Web なら WebSocket、iOS なら URLSessionWebSocketTask）に任せる。
 */
class Controller(
    initialLayout: Layout,
    private val gestureConfig: GestureConfig,
    private val send: (String) -> Unit,
) {
    /** Swift からは既定引数が使えないので、既定値だけで作るコンストラクタを用意しておく。 */
    constructor(send: (String) -> Unit) : this(Layouts.standard, GestureConfig(), send)

    /** 今の割り当て。PC から届いたプロファイルに合わせて [applyLayout] で差し替える。 */
    var layout: Layout = initialLayout
        private set

    private val recognizer = GestureRecognizer(configFor(ClientSettings()), ::onGesture)
    private val heldButtons = mutableSetOf<Int>()
    private var dragAccumulated = 0f

    private var rotateAccumulated = 0f
    private var panning = false
    private var touching = false

    /** iPad 側の設定。変えるとすぐ反映される。 */
    var settings: ClientSettings = ClientSettings()
        set(value) {
            field = value.normalized()
            rotateAccumulated = 0f
            recognizer.config = configFor(field)
        }

    private var knobLastAngle: Float? = null
    private var knobAccumulated = 0f

    val buttons: List<ButtonSpec> get() = layout.buttons

    val knob: KnobBinding? get() = layout.knob

    /** つまみの見た目の角度（度、時計回りが正）。起動してからの合計なので、表示の回転にそのまま使える。 */
    var knobAngleDeg: Float = 0f
        private set

    val strip: StripBinding? get() = layout.strip

    /** 帯の見た目のずれ（ポイント、下へなぞると正）。起動してからの合計なので、模様をずらすのにそのまま使える。 */
    var stripOffset: Float = 0f
        private set

    private var stripLastY: Float? = null
    private var stripAccumulated = 0f

    fun connected() = emit(Message.Hello(PROTOCOL_VERSION))

    /**
     * 割り当てを差し替える。押しっぱなしのボタンは、差し替える前の割り当てのキーで離しておく。
     * 同じ割り当てなら何もしない。
     */
    fun applyLayout(next: Layout) {
        if (next == layout) return
        for (index in heldButtons) {
            layout.buttons.getOrNull(index)?.let { emit(Message.Key(it.chord, KeyAction.UP)) }
        }
        heldButtons.clear()
        knobEnd()
        stripEnd()
        dragAccumulated = 0f
        layout = next
    }

    /** プロファイルを手で選ぶ。null なら前面のアプリに合わせた自動の切り替えに戻す。 */
    fun selectProfile(name: String?) = emit(Message.SelectProfile(name))

    /** 読んだクリスタの QR コードの URL を PC に渡して、クリスタにつないでもらう。クリスタの URL でなければ false。 */
    fun pairCompanion(url: String): Boolean {
        if (!CompanionLink.matches(url)) return false
        emit(Message.PairCompanion(url.trim()))
        return true
    }

    fun pointerDown(id: Long, x: Float, y: Float, timeMs: Long) = recognizer.down(id, x, y, timeMs)

    fun pointerMove(id: Long, x: Float, y: Float, timeMs: Long) = recognizer.move(id, x, y, timeMs)

    fun pointerUp(id: Long, timeMs: Long) = recognizer.up(id, timeMs)

    fun pointerCancel(id: Long) = recognizer.cancel(id)

    fun buttonDown(index: Int) {
        val button = layout.buttons.getOrNull(index) ?: return
        when (button.mode) {
            ButtonMode.TAP -> emit(Message.Key(button.chord, KeyAction.TAP))
            ButtonMode.HOLD -> if (heldButtons.add(index)) emit(Message.Key(button.chord, KeyAction.DOWN))
        }
    }

    fun buttonUp(index: Int) {
        val button = layout.buttons.getOrNull(index) ?: return
        if (button.mode == ButtonMode.HOLD && heldButtons.remove(index)) {
            emit(Message.Key(button.chord, KeyAction.UP))
        }
    }

    /**
     * つまみに指が触れた。座標はつまみの中心からの相対位置（y は下向きが正）。
     */
    fun knobBegin(x: Float, y: Float) {
        knobAccumulated = 0f
        knobLastAngle = if (hypot(x, y) >= KNOB_DEAD_ZONE) angleOf(x, y) else null
    }

    /** つまみの上で指が動いた。座標は [knobBegin] と同じく中心からの相対位置。 */
    fun knobMove(x: Float, y: Float) {
        val binding = layout.knob ?: return
        // 中心の近くは角度が暴れるので無視する
        if (hypot(x, y) < KNOB_DEAD_ZONE) return
        val angle = angleOf(x, y)
        val last = knobLastAngle
        knobLastAngle = angle
        if (last == null) return

        val delta = angleDelta(angle, last)
        knobAngleDeg += delta
        knobAccumulated += delta
        while (knobAccumulated >= binding.stepDeg) {
            emit(Message.Key(binding.positive, KeyAction.TAP))
            knobAccumulated -= binding.stepDeg
        }
        while (knobAccumulated <= -binding.stepDeg) {
            emit(Message.Key(binding.negative, KeyAction.TAP))
            knobAccumulated += binding.stepDeg
        }
    }

    fun knobEnd() {
        knobLastAngle = null
        knobAccumulated = 0f
    }

    /** 帯に指が触れた。y は帯の中での位置（下向きが正）。 */
    fun stripBegin(y: Float) {
        stripLastY = y
        stripAccumulated = 0f
    }

    /** 帯の上で指が動いた。 */
    fun stripMove(y: Float) {
        val binding = layout.strip ?: return
        val last = stripLastY ?: return
        stripLastY = y
        val dy = y - last
        stripOffset += dy
        // 上へなぞったときを正にする
        stripAccumulated -= dy
        while (stripAccumulated >= binding.stepPx) {
            emit(Message.Key(binding.up, KeyAction.TAP))
            stripAccumulated -= binding.stepPx
        }
        while (stripAccumulated <= -binding.stepPx) {
            emit(Message.Key(binding.down, KeyAction.TAP))
            stripAccumulated += binding.stepPx
        }
    }

    fun stripEnd() {
        stripLastY = null
        stripAccumulated = 0f
    }

    /** アプリが裏に回ったときなどに呼ぶ。押しっぱなしのキーが残らないようにする。 */
    fun releaseAll() {
        heldButtons.clear()
        // 受信アプリは ReleaseAll で移動（ドラッグ）も終わらせる
        panning = false
        touching = false
        emit(Message.ReleaseAll)
    }

    private fun onGesture(event: GestureEvent) {
        when (event) {
            is GestureEvent.Tap -> layout.tapBindings[event.fingers]?.let {
                emit(Message.Key(it, KeyAction.TAP))
            }

            is GestureEvent.Transform -> if (settings.touchGestures) {
                val speed = settings.panSpeed
                emit(
                    Message.Touch(
                        scale = event.scale.toDouble(),
                        rotationDeg = event.rotationDeg.toDouble(),
                        dx = (event.panX * speed).toDouble(),
                        dy = (event.panY * speed).toDouble(),
                    ),
                )
                touching = true
            } else {
                if (event.scale != 1f) emit(Message.Zoom(event.scale.toDouble()))
                if (event.rotationDeg != 0f) rotate(event.rotationDeg)
                if (event.panX != 0f || event.panY != 0f) {
                    val speed = settings.panSpeed
                    emit(Message.Pan((event.panX * speed).toDouble(), (event.panY * speed).toDouble()))
                    panning = true
                }
            }

            is GestureEvent.Drag -> {
                val binding = layout.drag ?: return
                // 縦方向は上に動かしたときを正にする
                dragAccumulated += if (binding.axis == Axis.HORIZONTAL) event.dx else -event.dy
                while (dragAccumulated >= binding.stepPx) {
                    emit(Message.Key(binding.positive, KeyAction.TAP))
                    dragAccumulated -= binding.stepPx
                }
                while (dragAccumulated <= -binding.stepPx) {
                    emit(Message.Key(binding.negative, KeyAction.TAP))
                    dragAccumulated += binding.stepPx
                }
            }

            GestureEvent.DragEnd -> dragAccumulated = 0f

            GestureEvent.TransformEnd -> {
                // 指を離したら、1 回分に届かなかった回転は捨てる
                rotateAccumulated = 0f
                if (panning) {
                    panning = false
                    emit(Message.PanEnd)
                }
                if (touching) {
                    touching = false
                    emit(Message.TouchEnd)
                }
            }
        }
    }

    /** 2 本指の回転を溜めて、設定した角度ごとに 1 回分として送る。 */
    private fun rotate(deltaDeg: Float) {
        val step = settings.rotateStepDeg
        rotateAccumulated += deltaDeg
        while (rotateAccumulated >= step) {
            emit(Message.RotateStep(clockwise = true))
            rotateAccumulated -= step
        }
        while (rotateAccumulated <= -step) {
            emit(Message.RotateStep(clockwise = false))
            rotateAccumulated += step
        }
    }

    /** 疑似タッチでは拡大縮小・回転・移動を同時に送るので、成分を絞らない。 */
    private fun configFor(settings: ClientSettings): GestureConfig = if (settings.touchGestures) {
        gestureConfig.copy(lockToDominant = false, panExclusive = false)
    } else {
        gestureConfig
    }

    private fun emit(message: Message) = send(message.encode())

    private fun angleOf(x: Float, y: Float): Float = (atan2(y, x) * 180.0 / PI).toFloat()

    private companion object {
        /** つまみの中心からこの距離（ポイント）より内側は角度を取らない。 */
        const val KNOB_DEAD_ZONE = 8f
    }
}
