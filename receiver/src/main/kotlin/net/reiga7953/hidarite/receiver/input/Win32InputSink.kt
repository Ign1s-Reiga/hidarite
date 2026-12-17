package net.reiga7953.hidarite.receiver.input

import com.sun.jna.platform.win32.BaseTSD
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import net.reiga7953.hidarite.receiver.KeyChord
import kotlin.math.roundToInt

/**
 * SendInput でキー、ホイール、マウスのドラッグを送る。
 *
 * SendInput は「今入力を受け取るウィンドウ」に届くので、描画ソフト以外（別の画面のチャット欄など）に
 * 文字が入ってしまわないよう、届く先のアプリが [filter] に合うときだけ送る。
 * キーは前面のウィンドウ、ホイールはマウスカーソルの下のウィンドウに届くので、それぞれで確かめる。
 * キーを離す入力だけは、押しっぱなしにならないよう常に送る。
 *
 * 注意: 管理者権限で動いているアプリには、管理者でない受信アプリから入力を送れない（UIPI）。
 * 描画ソフトを管理者で起動しているなら、受信アプリも管理者で起動すること。
 */
class Win32InputSink(
    private val log: (String) -> Unit,
    private val filter: AppFilter,
    private val probe: AppProbe,
) : InputSink {
    private var lastBlockedApp: String? = null

    override fun keyDown(vk: Int) {
        if (!allowed(probe.foregroundApp())) return
        sendKey(vk, up = false)
    }

    override fun keyUp(vk: Int) = sendKey(vk, up = true)

    override fun wheel(delta: Int, horizontal: Boolean) {
        if (!allowed(probe.appUnderCursor())) return
        val input = newInput()
        input.type = WinDef.DWORD(INPUT_MOUSE)
        input.input.setType("mi")
        input.input.mi.dx = WinDef.LONG(0)
        input.input.mi.dy = WinDef.LONG(0)
        // mouseData は符号付きの値を DWORD に詰める
        input.input.mi.mouseData = WinDef.DWORD(delta.toLong() and 0xFFFFFFFFL)
        input.input.mi.dwFlags = WinDef.DWORD(if (horizontal) MOUSEEVENTF_HWHEEL else MOUSEEVENTF_WHEEL)
        input.input.mi.time = WinDef.DWORD(0)
        input.input.mi.dwExtraInfo = BaseTSD.ULONG_PTR(0)
        dispatch(input)
    }

    // ドラッグ中の状態。カーソルの位置は自分で持っておき、絶対座標で動かす
    // （相対移動だと Windows のマウスの加速がかかって、指の動きと比例しなくなるため）
    private var dragOriginX = 0
    private var dragOriginY = 0
    private var dragX = 0.0
    private var dragY = 0.0
    private var dragging = false

    override fun beginDrag(): Boolean {
        if (dragging) return true
        if (!allowed(probe.foregroundApp()) || !allowed(probe.appUnderCursor())) return false
        val point = WinDef.POINT()
        if (!User32.INSTANCE.GetCursorPos(point)) return false
        dragOriginX = point.x
        dragOriginY = point.y
        dragX = point.x.toDouble()
        dragY = point.y.toDouble()
        dragging = true
        sendMouse(MOUSEEVENTF_LEFTDOWN)
        return true
    }

    override fun dragBy(dx: Double, dy: Double) {
        if (!dragging) return
        dragX += dx
        dragY += dy
        moveTo(dragX.roundToInt(), dragY.roundToInt())
    }

    override fun endDrag() {
        if (!dragging) return
        dragging = false
        sendMouse(MOUSEEVENTF_LEFTUP)
        // ペンで描いていた位置にカーソルを戻す
        moveTo(dragOriginX, dragOriginY)
    }

    private val touchInjector = Win32TouchInjector(log)

    // touchArea() を決めたときにマウスカーソルの下にあったウィンドウ
    private var touchWindow: WinDef.HWND? = null

    override fun touchArea(): TouchArea? {
        // タッチはその位置のウィンドウに届くので、カーソルの下のアプリで確かめる
        if (!allowed(probe.appUnderCursor())) return null
        if (!touchInjector.available()) return null
        val user32 = User32.INSTANCE
        val point = WinDef.POINT()
        if (!user32.GetCursorPos(point)) return null
        touchWindow = User32Ext.INSTANCE.WindowFromPoint(WinDef.POINT.ByValue(point.x, point.y))
        val monitor = user32.MonitorFromPoint(WinDef.POINT.ByValue(point.x, point.y), MONITOR_DEFAULTTONEAREST)
        val info = WinUser.MONITORINFO()
        if (!user32.GetMonitorInfo(monitor, info).booleanValue()) return null
        // タスクバーには触れないよう、作業領域の中に置く
        val work = info.rcWork
        return TouchArea(point.x, point.y, work.left, work.top, work.right, work.bottom)
    }

    override fun canTouch(contacts: List<TouchContact>): Boolean {
        val window = touchWindow ?: return false
        return contacts.all { User32Ext.INSTANCE.WindowFromPoint(WinDef.POINT.ByValue(it.x, it.y)) == window }
    }

    override fun touch(contacts: List<TouchContact>) = touchInjector.inject(contacts)

    private fun sendMouse(flags: Long, dx: Int = 0, dy: Int = 0) {
        val input = newInput()
        input.type = WinDef.DWORD(INPUT_MOUSE)
        input.input.setType("mi")
        input.input.mi.dx = WinDef.LONG(dx.toLong())
        input.input.mi.dy = WinDef.LONG(dy.toLong())
        input.input.mi.mouseData = WinDef.DWORD(0)
        input.input.mi.dwFlags = WinDef.DWORD(flags)
        input.input.mi.time = WinDef.DWORD(0)
        input.input.mi.dwExtraInfo = BaseTSD.ULONG_PTR(0)
        dispatch(input)
    }

    /** 画面の座標（全モニターをまとめた仮想画面上のピクセル）へ動かす。 */
    private fun moveTo(x: Int, y: Int) {
        val user32 = User32.INSTANCE
        val left = user32.GetSystemMetrics(SM_XVIRTUALSCREEN)
        val top = user32.GetSystemMetrics(SM_YVIRTUALSCREEN)
        val width = user32.GetSystemMetrics(SM_CXVIRTUALSCREEN).coerceAtLeast(2)
        val height = user32.GetSystemMetrics(SM_CYVIRTUALSCREEN).coerceAtLeast(2)
        val cx = x.coerceIn(left, left + width - 1)
        val cy = y.coerceIn(top, top + height - 1)
        // SendInput の絶対座標は仮想画面全体を 0〜65535 に割り当てたもの
        val nx = ((cx - left) * 65535.0 / (width - 1)).roundToInt()
        val ny = ((cy - top) * 65535.0 / (height - 1)).roundToInt()
        sendMouse(MOUSEEVENTF_MOVE or MOUSEEVENTF_ABSOLUTE or MOUSEEVENTF_VIRTUALDESK, nx, ny)
    }

    private fun sendKey(vk: Int, up: Boolean) {
        var flags = 0L
        if (up) flags = flags or KEYEVENTF_KEYUP
        if (vk in KeyChord.EXTENDED) flags = flags or KEYEVENTF_EXTENDEDKEY

        val input = newInput()
        input.type = WinDef.DWORD(INPUT_KEYBOARD)
        input.input.setType("ki")
        input.input.ki.wVk = WinDef.WORD(vk.toLong())
        input.input.ki.wScan = WinDef.WORD(0)
        input.input.ki.dwFlags = WinDef.DWORD(flags)
        input.input.ki.time = WinDef.DWORD(0)
        input.input.ki.dwExtraInfo = BaseTSD.ULONG_PTR(0)
        dispatch(input)
    }

    private fun allowed(app: String?): Boolean {
        if (filter.allows(app)) {
            lastBlockedApp = null
            return true
        }
        // 同じアプリに対しては 1 回だけ知らせる
        val name = app ?: "（不明）"
        if (name != lastBlockedApp) {
            lastBlockedApp = name
            log("$name は入力を送る対象ではないので送りませんでした（対象: ${filter.targets.joinToString()}）")
        }
        return false
    }

    private fun newInput(): WinUser.INPUT = WinUser.INPUT()

    private fun dispatch(input: WinUser.INPUT) {
        val inputs = arrayOf(input)
        val sent = User32.INSTANCE.SendInput(WinDef.DWORD(1), inputs, input.size())
        if (sent.toInt() == 0) {
            val error = Kernel32.INSTANCE.GetLastError()
            log("SendInput に失敗しました（エラー $error）。描画ソフトが管理者権限で動いていないか確認してください")
        }
    }

    private companion object {
        const val INPUT_MOUSE = 0L
        const val INPUT_KEYBOARD = 1L
        const val KEYEVENTF_EXTENDEDKEY = 0x0001L
        const val KEYEVENTF_KEYUP = 0x0002L
        const val MOUSEEVENTF_WHEEL = 0x0800L
        const val MOUSEEVENTF_HWHEEL = 0x1000L
        const val MOUSEEVENTF_MOVE = 0x0001L
        const val MOUSEEVENTF_LEFTDOWN = 0x0002L
        const val MOUSEEVENTF_LEFTUP = 0x0004L
        const val MOUSEEVENTF_VIRTUALDESK = 0x4000L
        const val MOUSEEVENTF_ABSOLUTE = 0x8000L
        const val SM_XVIRTUALSCREEN = 76
        const val SM_YVIRTUALSCREEN = 77
        const val SM_CXVIRTUALSCREEN = 78
        const val SM_CYVIRTUALSCREEN = 79
        const val MONITOR_DEFAULTTONEAREST = 2
    }
}
