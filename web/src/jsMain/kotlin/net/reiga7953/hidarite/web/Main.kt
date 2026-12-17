package net.reiga7953.hidarite.web

import kotlinx.browser.document
import kotlinx.browser.window
import net.reiga7953.hidarite.ClientSettings
import net.reiga7953.hidarite.Controller
import net.reiga7953.hidarite.layout.ButtonMode
import net.reiga7953.hidarite.protocol.ServerMessage
import net.reiga7953.hidarite.protocol.ServerMessages
import org.w3c.dom.Element
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLOptionElement
import org.w3c.dom.HTMLSelectElement
import org.w3c.dom.WebSocket
import org.w3c.dom.events.Event
import org.w3c.dom.pointerevents.PointerEvent
import kotlin.js.Date
import kotlin.math.round

external fun encodeURIComponent(value: String): String

fun main() {
    val status = document.getElementById("status") as HTMLElement
    val connection = Connection(wsUrl(token())) { state ->
        status.setAttribute("data-state", state.name.lowercase())
        status.textContent = when (state) {
            Connection.State.CONNECTING -> "接続中…"
            Connection.State.OPEN -> "接続済み（${window.location.host}）"
            Connection.State.CLOSED -> "切断されました。再接続します…"
        }
    }
    val controller = Controller { line -> connection.send(line) }
    connection.onOpen = { controller.connected() }

    val profilePicker = setUpProfilePicker(controller)
    // PC から今のプロファイルが届いたら、その割り当てで画面を作り直す
    connection.onMessage = { line ->
        when (val message = ServerMessages.decode(line)) {
            is ServerMessage.Profiles -> {
                val changed = message.current.layout != controller.layout
                controller.applyLayout(message.current.layout)
                if (changed) renderLayout(controller)
                profilePicker(message)
            }
            // クリスタとの接続は iPad アプリで QR コードを読んで始める（Web 版はカメラで読めない）
            is ServerMessage.CompanionStatus, null -> Unit
        }
    }

    setUpKnob(controller, 0)
    setUpKnob(controller, 1)
    setUpStrip(controller)
    renderLayout(controller)
    setUpSurface(controller)
    setUpSettings(controller)
    blockSafariGestures()
    keepScreenAwake()

    // 裏に回ったときに押しっぱなしのキーが残らないようにする
    document.addEventListener("visibilitychange", {
        if (document.asDynamic().hidden == true) controller.releaseAll()
    })

    connection.connect()
}

/** 今の割り当てで、ボタンを作り直し、つまみと帯の名前と表示を合わせる。 */
private fun renderLayout(controller: Controller) {
    renderButtons(controller)

    val knobs = controller.knobs
    for (index in 0..1) {
        val knob = knobs.getOrNull(index)
        (document.getElementById("knob-area-$index") as HTMLElement).style.display = if (knob == null) "none" else ""
        (document.getElementById("knob-label-$index") as HTMLElement).textContent = knob?.label ?: ""
    }

    val strip = controller.strip
    (document.getElementById("strip-area") as HTMLElement).style.display = if (strip == null) "none" else ""
    (document.getElementById("strip-label") as HTMLElement).textContent = strip?.label ?: ""
}

/**
 * 設定画面のプロファイルの選択肢と、上のバーの今のプロファイル名。返り値に PC から届いた状態を渡すと、選択肢と選ばれているものを合わせる。
 * 先頭の「自動」は、前面のアプリに合わせて切り替える。
 */
private fun setUpProfilePicker(controller: Controller): (ServerMessage.Profiles) -> Unit {
    val select = document.getElementById("profile") as HTMLSelectElement
    val currentName = document.getElementById("profile-name") as HTMLElement
    select.addEventListener("change", {
        controller.selectProfile(select.value.takeIf { it.isNotEmpty() })
    })
    return { state ->
        // 選択肢の作り直しで、選んでいる途中の表示が飛ばないよう、変わったときだけ作り直す
        val autoLabel = "自動（${state.current.name}）"
        val labels = listOf(autoLabel) + state.names
        val current = (0 until select.options.length).map { (select.options.item(it) as HTMLOptionElement).text }
        if (current != labels) {
            select.innerHTML = ""
            labels.forEachIndexed { i, label ->
                val option = document.createElement("option") as HTMLOptionElement
                option.text = label
                option.value = if (i == 0) "" else label
                select.appendChild(option)
            }
        }
        select.value = if (state.auto) "" else state.current.name
        select.hidden = false
        currentName.textContent = if (state.auto) state.current.name else "${state.current.name}（固定）"
    }
}

private fun renderButtons(controller: Controller) {
    val container = document.getElementById("buttons") as HTMLElement
    container.innerHTML = ""
    controller.buttons.forEachIndexed { index, spec ->
        val el = document.createElement("div") as HTMLElement
        el.className = "key"
        el.textContent = spec.label
        el.setAttribute("data-mode", if (spec.mode == ButtonMode.HOLD) "hold" else "tap")

        el.addEventListener("pointerdown", { e ->
            e.preventDefault()
            capturePointer(el, e.unsafeCast<PointerEvent>().pointerId)
            el.classList.add("pressed")
            controller.buttonDown(index)
        })
        val release = { _: Event ->
            el.classList.remove("pressed")
            controller.buttonUp(index)
        }
        el.addEventListener("pointerup", release)
        el.addEventListener("pointercancel", release)

        container.appendChild(el)
    }
}

/** つまみの操作を受ける。名前と表示する・しないは [renderLayout] で合わせる。 */
/** index 番目（Controller.knobs の並び）のつまみ。 */
private fun setUpKnob(controller: Controller, index: Int) {
    val knob = document.getElementById("knob-$index") as HTMLElement
    val face = document.getElementById("knob-face-$index") as HTMLElement
    var activePointer: Int? = null

    // つまみの中心。触れたときに 1 回だけ測る。
    // 動かすたびに測ると、直前に書き換えた回転のせいで毎回レイアウトの計算し直しが起きて重くなる
    var centerX = 0.0
    var centerY = 0.0

    fun feed(pe: PointerEvent) {
        controller.knobMove(index, (pe.clientX - centerX).toFloat(), (pe.clientY - centerY).toFloat())
    }

    // 見た目の更新は 1 フレームに 1 回にまとめる
    var frameRequested = false
    fun scheduleRedraw() {
        if (frameRequested) return
        frameRequested = true
        window.requestAnimationFrame {
            frameRequested = false
            face.style.transform = "rotate(${controller.knobAngleDeg(index)}deg)"
        }
    }

    knob.addEventListener("pointerdown", { e ->
        val pe = e.unsafeCast<PointerEvent>()
        e.preventDefault()
        if (activePointer != null) return@addEventListener
        activePointer = pe.pointerId
        capturePointer(knob, pe.pointerId)
        knob.classList.add("active")
        val rect = knob.getBoundingClientRect()
        centerX = rect.left + rect.width / 2
        centerY = rect.top + rect.height / 2
        controller.knobBegin(index, (pe.clientX - centerX).toFloat(), (pe.clientY - centerY).toFloat())
    })
    knob.addEventListener("pointermove", { e ->
        val pe = e.unsafeCast<PointerEvent>()
        if (pe.pointerId != activePointer) return@addEventListener
        e.preventDefault()
        // ブラウザが 1 回にまとめた途中の動きも拾って、角度の取りこぼしを減らす
        forEachCoalesced(pe, ::feed)
        scheduleRedraw()
    })
    val release = { e: Event ->
        val pe = e.unsafeCast<PointerEvent>()
        if (pe.pointerId == activePointer) {
            activePointer = null
            knob.classList.remove("active")
            controller.knobEnd(index)
        }
    }
    knob.addEventListener("pointerup", release)
    knob.addEventListener("pointercancel", release)
}

/** 帯の操作を受ける。名前と表示する・しないは [renderLayout] で合わせる。 */
private fun setUpStrip(controller: Controller) {
    val strip = document.getElementById("strip") as HTMLElement
    val face = document.getElementById("strip-face") as HTMLElement
    var activePointer: Int? = null

    var frameRequested = false
    fun scheduleRedraw() {
        if (frameRequested) return
        frameRequested = true
        window.requestAnimationFrame {
            frameRequested = false
            // 模様は 1 周期ごとに同じなので、ずれを 0〜1 周期に収める
            val shift = ((controller.stripOffset % STRIP_PATTERN_PX) + STRIP_PATTERN_PX) % STRIP_PATTERN_PX
            face.style.transform = "translateY(${shift}px)"
        }
    }

    strip.addEventListener("pointerdown", { e ->
        val pe = e.unsafeCast<PointerEvent>()
        e.preventDefault()
        if (activePointer != null) return@addEventListener
        activePointer = pe.pointerId
        capturePointer(strip, pe.pointerId)
        strip.classList.add("active")
        controller.stripBegin(pe.clientY.toFloat())
    })
    strip.addEventListener("pointermove", { e ->
        val pe = e.unsafeCast<PointerEvent>()
        if (pe.pointerId != activePointer) return@addEventListener
        e.preventDefault()
        forEachCoalesced(pe) { controller.stripMove(it.clientY.toFloat()) }
        scheduleRedraw()
    })
    val release = { e: Event ->
        val pe = e.unsafeCast<PointerEvent>()
        if (pe.pointerId == activePointer) {
            activePointer = null
            strip.classList.remove("active")
            controller.stripEnd()
        }
    }
    strip.addEventListener("pointerup", release)
    strip.addEventListener("pointercancel", release)
}

/** 帯の溝の模様 1 周期の高さ（style.css の #strip-face と合わせる）。 */
private const val STRIP_PATTERN_PX = 24f

/** ブラウザが 1 回にまとめた途中の動きも含めて、順に渡す。 */
private fun forEachCoalesced(pe: PointerEvent, block: (PointerEvent) -> Unit) {
    val coalesced = pe.asDynamic().getCoalescedEvents
    if (jsTypeOf(coalesced) == "function") {
        val events = pe.asDynamic().getCoalescedEvents().unsafeCast<Array<PointerEvent>>()
        if (events.isEmpty()) block(pe) else events.forEach(block)
    } else {
        block(pe)
    }
}

private fun setUpSurface(controller: Controller) {
    val surface = document.getElementById("surface") as HTMLElement
    val dots = mutableMapOf<Int, HTMLElement>()

    fun placeDot(id: Int, pe: PointerEvent) {
        val rect = surface.getBoundingClientRect()
        val dot = dots.getOrPut(id) {
            (document.createElement("div") as HTMLElement).also {
                it.className = "touch-dot"
                surface.appendChild(it)
            }
        }
        dot.style.left = "${pe.clientX - rect.left}px"
        dot.style.top = "${pe.clientY - rect.top}px"
    }

    fun removeDot(id: Int) {
        dots.remove(id)?.let { surface.removeChild(it) }
    }

    surface.addEventListener("pointerdown", { e ->
        val pe = e.unsafeCast<PointerEvent>()
        e.preventDefault()
        capturePointer(surface, pe.pointerId)
        controller.pointerDown(pe.pointerId.toLong(), pe.clientX.toFloat(), pe.clientY.toFloat(), now())
        placeDot(pe.pointerId, pe)
    })
    surface.addEventListener("pointermove", { e ->
        val pe = e.unsafeCast<PointerEvent>()
        if (pe.pointerId !in dots) return@addEventListener
        e.preventDefault()
        controller.pointerMove(pe.pointerId.toLong(), pe.clientX.toFloat(), pe.clientY.toFloat(), now())
        placeDot(pe.pointerId, pe)
    })
    surface.addEventListener("pointerup", { e ->
        val pe = e.unsafeCast<PointerEvent>()
        controller.pointerUp(pe.pointerId.toLong(), now())
        removeDot(pe.pointerId)
    })
    surface.addEventListener("pointercancel", { e ->
        val pe = e.unsafeCast<PointerEvent>()
        controller.pointerCancel(pe.pointerId.toLong())
        removeDot(pe.pointerId)
    })
}

private const val ROTATE_STEP_KEY = "hidarite.rotateStepDeg"
private const val PAN_SPEED_KEY = "hidarite.panSpeed"
private const val TOUCH_GESTURES_KEY = "hidarite.touchGestures"

/** 設定画面。値は localStorage に保存して、次に開いたときにも使う。 */
private fun setUpSettings(controller: Controller) {
    val overlay = document.getElementById("settings") as HTMLElement
    val rotateSlider = document.getElementById("rotate-step") as HTMLInputElement
    val rotateLabel = document.getElementById("rotate-step-value") as HTMLElement
    val panSlider = document.getElementById("pan-speed") as HTMLInputElement
    val panLabel = document.getElementById("pan-speed-value") as HTMLElement
    val touchToggle = document.getElementById("touch-gestures") as HTMLInputElement
    val rotateField = document.getElementById("rotate-step-field") as HTMLElement

    rotateSlider.min = ClientSettings.MIN_ROTATE_STEP_DEG.toInt().toString()
    rotateSlider.max = ClientSettings.MAX_ROTATE_STEP_DEG.toInt().toString()
    rotateSlider.step = "1"
    panSlider.min = ClientSettings.MIN_PAN_SPEED.toString()
    panSlider.max = ClientSettings.MAX_PAN_SPEED.toString()
    panSlider.step = "0.1"

    fun apply(next: ClientSettings, save: Boolean) {
        // 移動の速さは小数第 1 位までにそろえる
        controller.settings = next.copy(panSpeed = round(next.panSpeed * 10f) / 10f)
        // 範囲外の値は Controller 側で丸められるので、丸めたあとの値を表示・保存する
        val actual = controller.settings
        val rotate = actual.rotateStepDeg.toInt()
        val pan = actual.panSpeed.asDynamic().toFixed(1) as String
        rotateSlider.value = rotate.toString()
        rotateLabel.textContent = "$rotate°"
        panSlider.value = pan
        panLabel.textContent = "×$pan"
        touchToggle.checked = actual.touchGestures
        // 疑似タッチでは回転を刻まないので、回転の刻みは薄く表示する
        rotateField.classList.toggle("inactive", actual.touchGestures)
        if (save) {
            storageSet(ROTATE_STEP_KEY, rotate.toString())
            storageSet(PAN_SPEED_KEY, pan)
            storageSet(TOUCH_GESTURES_KEY, actual.touchGestures.toString())
        }
    }

    apply(
        ClientSettings(
            rotateStepDeg = storageGet(ROTATE_STEP_KEY)?.toFloatOrNull() ?: ClientSettings.DEFAULT_ROTATE_STEP_DEG,
            panSpeed = storageGet(PAN_SPEED_KEY)?.toFloatOrNull() ?: ClientSettings.DEFAULT_PAN_SPEED,
            touchGestures = storageGet(TOUCH_GESTURES_KEY)?.let { it == "true" } ?: ClientSettings.DEFAULT_TOUCH_GESTURES,
        ),
        save = false,
    )

    fun update(change: (ClientSettings) -> ClientSettings) = apply(change(controller.settings), save = true)

    rotateSlider.addEventListener("input", { update { it.copy(rotateStepDeg = rotateSlider.value.toFloat()) } })
    document.getElementById("rotate-step-down")?.addEventListener("click", {
        update { it.copy(rotateStepDeg = it.rotateStepDeg - 1f) }
    })
    document.getElementById("rotate-step-up")?.addEventListener("click", {
        update { it.copy(rotateStepDeg = it.rotateStepDeg + 1f) }
    })

    touchToggle.addEventListener("change", { update { it.copy(touchGestures = touchToggle.checked) } })

    panSlider.addEventListener("input", { update { it.copy(panSpeed = panSlider.value.toFloat()) } })
    document.getElementById("pan-speed-down")?.addEventListener("click", {
        update { it.copy(panSpeed = it.panSpeed - 0.1f) }
    })
    document.getElementById("pan-speed-up")?.addEventListener("click", {
        update { it.copy(panSpeed = it.panSpeed + 0.1f) }
    })

    document.getElementById("settings-reset")?.addEventListener("click", {
        storageRemove(ROTATE_STEP_KEY)
        storageRemove(PAN_SPEED_KEY)
        storageRemove(TOUCH_GESTURES_KEY)
        apply(ClientSettings(), save = false)
    })

    document.getElementById("settings-open")?.addEventListener("click", { overlay.hidden = false })
    document.getElementById("settings-close")?.addEventListener("click", { overlay.hidden = true })
    // 背景（シートの外）を押しても閉じる
    overlay.addEventListener("click", { e -> if (e.target == overlay) overlay.hidden = true })
}

// localStorage は使えない場面（プライベートブラウズの制限など）で例外を投げることがあるので、失敗しても止めない
private fun storageGet(key: String): String? = try {
    window.localStorage.getItem(key)
} catch (e: Throwable) {
    null
}

private fun storageSet(key: String, value: String) {
    try {
        window.localStorage.setItem(key, value)
    } catch (e: Throwable) {
        // 保存できなくても、今回の設定は効いている
    }
}

private fun storageRemove(key: String) {
    try {
        window.localStorage.removeItem(key)
    } catch (e: Throwable) {
        // 無視してよい
    }
}

/** CSS の touch-action だけでは止まらない Safari 独自のピンチ・ダブルタップズームを止める。 */
/**
 * 開いている間は画面をスリープさせない（Screen Wake Lock API）。
 * 裏に回ると自動で外れるので、表に戻ったときと触ったときに取り直す（Safari は操作のあとでないと取れないことがある）。
 */
private fun keepScreenAwake() {
    val wakeLock = window.navigator.asDynamic().wakeLock ?: return
    var sentinel: dynamic = null
    var requesting = false
    fun request() {
        if (document.asDynamic().hidden == true || requesting) return
        if (sentinel != null && sentinel.released != true) return
        requesting = true
        try {
            wakeLock.request("screen").then(
                { lock: dynamic -> sentinel = lock; requesting = false },
                { _: dynamic -> requesting = false },
            )
        } catch (e: Throwable) {
            requesting = false
        }
    }
    request()
    document.addEventListener("visibilitychange", { request() })
    document.addEventListener("pointerdown", { request() })
}

private fun blockSafariGestures() {
    val options: dynamic = js("({ passive: false })")
    for (type in listOf("gesturestart", "gesturechange", "gestureend", "dblclick")) {
        document.addEventListener(type, { e -> e.preventDefault() }, options)
    }
    document.addEventListener("touchmove", { e ->
        // 設定画面のスライダーは指で動かせるようにする
        val insideSettings = (e.target as? Element)?.closest("#settings") != null
        if (!insideSettings) e.preventDefault()
    }, options)
}

private fun capturePointer(el: HTMLElement, pointerId: Int) {
    try {
        el.asDynamic().setPointerCapture(pointerId)
    } catch (e: Throwable) {
        // 古いブラウザでは使えないが、無くても動くので無視する
    }
}

private fun now(): Long = Date.now().toLong()

/**
 * 接続用のトークン。アドレスの ?t= にあればそれを使って覚えておき、無ければ前に覚えたものを使う
 * （ホーム画面から開いたときに、アドレスからトークンが落ちていても繋がるように）。
 */
private fun token(): String {
    val fromQuery = readQuery("t")
    if (fromQuery.isNotEmpty()) {
        storageSet(TOKEN_KEY, fromQuery)
        return fromQuery
    }
    return storageGet(TOKEN_KEY) ?: ""
}

private const val TOKEN_KEY = "hidarite.token"

private fun readQuery(name: String): String {
    val params: dynamic = js("new URLSearchParams(window.location.search)")
    return (params.get(name) as String?) ?: ""
}

private fun wsUrl(token: String): String {
    val scheme = if (window.location.protocol == "https:") "wss" else "ws"
    return "$scheme://${window.location.host}/ws?t=${encodeURIComponent(token)}"
}

/** 切れたら 1 秒ごとに再接続する WebSocket。 */
private class Connection(
    private val url: String,
    private val onState: (State) -> Unit,
) {
    enum class State { CONNECTING, OPEN, CLOSED }

    var onOpen: () -> Unit = {}
    var onMessage: (String) -> Unit = {}
    private var socket: WebSocket? = null

    fun connect() {
        onState(State.CONNECTING)
        val ws = WebSocket(url)
        ws.onopen = {
            onState(State.OPEN)
            onOpen()
        }
        ws.onmessage = { event ->
            (event.data as? String)?.let(onMessage)
        }
        ws.onclose = {
            onState(State.CLOSED)
            window.setTimeout({ connect() }, 1000)
        }
        socket = ws
    }

    fun send(line: String) {
        val ws = socket ?: return
        if (ws.readyState == WebSocket.OPEN) ws.send(line)
    }
}
