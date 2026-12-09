package net.reiga7953.hidarite.receiver.input

import com.sun.jna.platform.win32.BaseTSD
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import net.reiga7953.hidarite.receiver.KeyChord

/**
 * SendInput でキーとホイールを送る。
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
    }
}
