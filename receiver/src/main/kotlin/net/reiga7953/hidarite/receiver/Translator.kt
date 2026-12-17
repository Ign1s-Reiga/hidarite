package net.reiga7953.hidarite.receiver

import net.reiga7953.hidarite.protocol.KeyAction
import net.reiga7953.hidarite.protocol.Message
import net.reiga7953.hidarite.protocol.PROTOCOL_VERSION
import net.reiga7953.hidarite.receiver.csp.ClipStudioRemote
import net.reiga7953.hidarite.receiver.csp.NoClipStudioRemote
import net.reiga7953.hidarite.receiver.input.InputSink
import net.reiga7953.hidarite.receiver.input.TouchContact
import net.reiga7953.hidarite.receiver.input.TouchPhase
import kotlin.math.abs
import kotlin.math.ln

/**
 * 受け取ったメッセージを、実際のキー入力・ホイール入力に変える。
 * 1 つの接続につき 1 つ作る。押しっぱなしのキーを覚えておき、切断時に必ず離す。
 *
 * @param currentProfile 今の前面のアプリに合ったプロファイルを返す。ジェスチャーを受け取るたびに呼ぶ
 * @param remote クリスタに直接頼む操作（コンパニオンモード）。頼めないときはキー操作に戻す
 */
class Translator(
    private val currentProfile: () -> Profile,
    private val sink: InputSink,
    private val log: (String) -> Unit = {},
    private val remote: ClipStudioRemote = NoClipStudioRemote,
) {
    /** プロファイルが 1 つに決まっているとき（テストなど）。 */
    constructor(profile: Profile, sink: InputSink, log: (String) -> Unit = {}) : this({ profile }, sink, log)

    private val held = linkedSetOf<Int>()
    private val chordCache = mutableMapOf<String, KeyChord?>()

    private var profile: Profile = currentProfile()
    private var zoomAccumulated = 0.0
    private var panXAccumulated = 0.0
    private var panYAccumulated = 0.0

    // 手のひらツールでドラッグ中なら、そのために押したキー（もともと押されていたキーは含まない）
    private var handDragKeys: List<Int>? = null

    // ドラッグを始められなかった（対象外のアプリの上だった）ので、PanEnd まで移動を無視する
    private var panBlocked = false

    // 疑似タッチの指。iPad の 2 本指の変形をそのまま写す
    private val fingers = VirtualFingers()

    // 疑似タッチを置けなかったので、TouchEnd まで無視する
    private var touchBlocked = false

    fun handle(message: Message) {
        // ドラッグの途中ではプロファイルを変えない（手のひらツールのキーを押したままになるのを防ぐ）
        val gesture = message is Message.Zoom || message is Message.RotateStep || message is Message.Pan
        if (gesture && handDragKeys == null) {
            updateProfile()
        }
        when (message) {
            is Message.Hello -> hello(message.version)
            is Message.Key -> key(message)
            is Message.Zoom -> zoom(message.factor)
            is Message.RotateStep -> rotateStep(message.clockwise)
            is Message.Pan -> pan(message.dx, message.dy)
            Message.PanEnd -> endPan()
            is Message.Touch -> touch(message)
            Message.TouchEnd -> endTouch()
            is Message.Adjust -> adjust(message)
            is Message.QuickAccess -> quickAccess(message)
            Message.ReleaseAll -> releaseAll()
            // プロファイルの切り替えとクリスタとの接続は Server で扱う
            is Message.SelectProfile, is Message.PairCompanion -> Unit
        }
    }

    fun releaseAll() {
        endTouch()
        endPan()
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

    /** つまみ 1 回分。クリスタに頼めなければ、代わりのキーを回数分送る。 */
    private fun adjust(message: Message.Adjust) {
        if (remote.adjust(message.target, message.steps)) return
        if (message.fallback.isEmpty()) return
        val chord = chord(message.fallback) ?: return
        repeat(abs(message.steps)) { tap(chord) }
    }

    /** クイックアクセスの項目を実行する。クリスタに頼めなければ代わりのキーを送る。 */
    private fun quickAccess(message: Message.QuickAccess) {
        if (remote.quickAccess(message.name)) return
        if (message.fallback.isEmpty()) return
        chord(message.fallback)?.let(::tap)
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

    private fun hello(version: Int) {
        if (version == PROTOCOL_VERSION) {
            log("iPad が接続しました（プロトコル v$version）")
        } else {
            log("iPad のページが古い（v$version、受信アプリは v$PROTOCOL_VERSION）。iPad のページを再読み込みしてください")
        }
    }

    /** キャンバスを 1 回分回す。何度ごとに 1 回にするかは iPad 側の設定で決まる。 */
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
            panXAccumulated = 0.0
            panYAccumulated = 0.0
        }
    }

    private fun pan(dx: Double, dy: Double) {
        when (profile.panMode) {
            PanMode.NONE -> Unit
            PanMode.HAND_DRAG -> handDrag(dx, dy)
            PanMode.WHEEL -> wheelPan(dx, dy)
        }
    }

    /** 手のひらツールのキーを押しながら左ボタンでドラッグする。指の動きにそのままついてくる。 */
    private fun handDrag(dx: Double, dy: Double) {
        if (panBlocked) return
        if (handDragKeys == null) {
            val chord = chord(profile.panKey) ?: return
            // 「手のひら」ボタンなどで既に押されているキーは押し直さず、あとで離しもしない
            val keys = chord.keys.filter { it !in held }
            keys.forEach { held.add(it); sink.keyDown(it) }
            if (!sink.beginDrag()) {
                keys.asReversed().forEach { held.remove(it); sink.keyUp(it) }
                panBlocked = true
                return
            }
            handDragKeys = keys
        }
        val sign = if (profile.invertPan) -1.0 else 1.0
        sink.dragBy(dx * sign, dy * sign)
    }

    private fun endPan() {
        panBlocked = false
        panXAccumulated = 0.0
        panYAccumulated = 0.0
        val keys = handDragKeys ?: return
        handDragKeys = null
        sink.endDrag()
        keys.asReversed().forEach { held.remove(it); sink.keyUp(it) }
    }

    private fun touch(message: Message.Touch) {
        if (touchBlocked) return
        if (!fingers.active) {
            val area = sink.touchArea()
            if (area == null) {
                touchBlocked = true
                return
            }
            if (!put(fingers.begin(area))) return
        }
        val frame = fingers.move(message.scale, message.rotationDeg, message.dx, message.dy)
        if (frame.isNotEmpty()) put(frame)
    }

    /** 指のフレームを流す。置くときに指の下が置いてはいけない場所なら、置かずに TouchEnd まで止める。 */
    private fun put(frame: List<TouchContact>): Boolean {
        if (frame.first().phase == TouchPhase.DOWN && !sink.canTouch(frame)) {
            fingers.end() // まだ置いていないので、離すフレームは流さない
            touchBlocked = true
            log("疑似タッチの指がペンの下とは別のウィンドウ（パレットや別のアプリ）にかかるので、送りませんでした。ペンをキャンバスの内側に寄せてください")
            return false
        }
        sink.touch(frame)
        return true
    }

    private fun endTouch() {
        touchBlocked = false
        val up = fingers.end()
        if (up.isNotEmpty()) sink.touch(up)
    }

    private fun wheelPan(dx: Double, dy: Double) {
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
