package net.reiga7953.hidarite.receiver

import net.reiga7953.hidarite.protocol.KeyAction
import net.reiga7953.hidarite.protocol.Message
import net.reiga7953.hidarite.receiver.input.InputSink
import kotlin.math.abs
import kotlin.math.ln

/**
 * 受け取ったメッセージを、実際のキー入力・ホイール入力に変える。
 * 1 つの接続につき 1 つ作る。押しっぱなしのキーを覚えておき、切断時に必ず離す。
 *
 * @param currentProfile 今の前面のアプリに合ったプロファイルを返す。ジェスチャーを受け取るたびに呼ぶ
 */
class Translator(
    private val currentProfile: () -> Profile,
    private val sink: InputSink,
    private val log: (String) -> Unit = {},
) {
    /** プロファイルが 1 つに決まっているとき（テストなど）。 */
    constructor(profile: Profile, sink: InputSink, log: (String) -> Unit = {}) : this({ profile }, sink, log)

    private val held = linkedSetOf<Int>()
    private val chordCache = mutableMapOf<String, KeyChord?>()

    private var profile: Profile = currentProfile()
    private var zoomAccumulated = 0.0
    private var rotateAccumulated = 0.0
    private var panXAccumulated = 0.0
    private var panYAccumulated = 0.0

    fun handle(message: Message) {
        if (message is Message.Zoom || message is Message.Rotate || message is Message.Pan) {
            updateProfile()
        }
        when (message) {
            is Message.Hello -> log("iPad が接続しました（プロトコル v${message.version}）")
            is Message.Key -> key(message)
            is Message.Zoom -> zoom(message.factor)
            is Message.Rotate -> rotate(message.degrees)
            is Message.Pan -> pan(message.dx, message.dy)
            Message.ReleaseAll -> releaseAll()
        }
    }

    fun releaseAll() {
        // JDK 21 の SequencedCollection.reversed() に解決されないよう、List にしてから逆順にする
        for (vk in held.toList().asReversed()) sink.keyUp(vk)
        held.clear()
    }

    private fun key(message: Message.Key) {
        val chord = chord(message.chord) ?: return
        when (message.action) {
            KeyAction.TAP -> tap(chord)
            KeyAction.DOWN -> press(chord)
            KeyAction.UP -> release(chord)
        }
    }

    private fun press(chord: KeyChord) {
        for (vk in chord.keys) if (held.add(vk)) sink.keyDown(vk)
    }

    private fun release(chord: KeyChord) {
        for (vk in chord.keys.asReversed()) if (held.remove(vk)) sink.keyUp(vk)
    }

    /** 押して離す。押しっぱなし中のキー（スポイト中の Alt など）は触らない。 */
    private fun tap(chord: KeyChord) {
        val keys = chord.keys.filter { it !in held }
        keys.forEach(sink::keyDown)
        keys.asReversed().forEach(sink::keyUp)
    }

    private fun zoom(factor: Double) {
        zoomAccumulated += ln(factor)
        val step = ln(profile.zoomStepRatio)
        while (zoomAccumulated >= step) {
            zoomStep(zoomIn = true)
            zoomAccumulated -= step
        }
        while (zoomAccumulated <= -step) {
            zoomStep(zoomIn = false)
            zoomAccumulated += step
        }
    }

    private fun zoomStep(zoomIn: Boolean) {
        when (profile.zoomMode) {
            ZoomMode.CTRL_WHEEL -> withModifier(KeyChord.VK_CONTROL) {
                sink.wheel(if (zoomIn) WHEEL_DELTA else -WHEEL_DELTA, horizontal = false)
            }
            ZoomMode.WHEEL -> sink.wheel(if (zoomIn) WHEEL_DELTA else -WHEEL_DELTA, horizontal = false)
            ZoomMode.KEYS -> chord(if (zoomIn) profile.zoomIn else profile.zoomOut)?.let(::tap)
        }
    }

    private fun rotate(degrees: Double) {
        rotateAccumulated += degrees
        val step = profile.rotateStepDeg
        while (rotateAccumulated >= step) {
            rotateStep(clockwise = true)
            rotateAccumulated -= step
        }
        while (rotateAccumulated <= -step) {
            rotateStep(clockwise = false)
            rotateAccumulated += step
        }
    }

    private fun rotateStep(clockwise: Boolean) {
        when (profile.rotateMode) {
            RotateMode.KEYS -> chord(if (clockwise) profile.rotateRight else profile.rotateLeft)?.let(::tap)
            RotateMode.SHIFT_WHEEL -> withModifier(KeyChord.VK_SHIFT) {
                // 時計回りをホイールの手前（負）に割り当てる。逆なら rotate.invert で反転する
                val delta = if (clockwise != profile.invertRotate) -WHEEL_DELTA else WHEEL_DELTA
                sink.wheel(delta, horizontal = false)
            }
        }
    }

    /** 前面のアプリが変わってプロファイルが変わったら、途中まで溜めた量は捨てる。 */
    private fun updateProfile() {
        val next = currentProfile()
        if (next != profile) {
            profile = next
            zoomAccumulated = 0.0
            rotateAccumulated = 0.0
            panXAccumulated = 0.0
            panYAccumulated = 0.0
        }
    }

    private fun pan(dx: Double, dy: Double) {
        if (profile.panMode == PanMode.NONE) return
        val sign = if (profile.invertPan) -1 else 1
        panXAccumulated += dx
        panYAccumulated += dy
        val step = profile.panStepPx
        // 指の動きに画面がついてくる向きにする:
        // 指を下へ → 上へスクロール（ホイール正）、指を右へ → 左へスクロール（横ホイール負）
        while (abs(panYAccumulated) >= step) {
            val down = panYAccumulated > 0
            sink.wheel(sign * if (down) WHEEL_DELTA else -WHEEL_DELTA, horizontal = false)
            panYAccumulated -= if (down) step else -step
        }
        while (abs(panXAccumulated) >= step) {
            val right = panXAccumulated > 0
            sink.wheel(sign * if (right) -WHEEL_DELTA else WHEEL_DELTA, horizontal = true)
            panXAccumulated -= if (right) step else -step
        }
    }

    private inline fun withModifier(vk: Int, block: () -> Unit) {
        val alreadyHeld = vk in held
        if (!alreadyHeld) sink.keyDown(vk)
        block()
        if (!alreadyHeld) sink.keyUp(vk)
    }

    private fun chord(text: String): KeyChord? = chordCache.getOrPut(text) {
        KeyChord.parse(text).also { if (it == null) log("解釈できないキー: $text") }
    }

    companion object {
        const val WHEEL_DELTA = 120
    }
}
