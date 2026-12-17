package net.reiga7953.hidarite.receiver.input

import com.sun.jna.Native
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions

/** 入力が届く先のアプリ（実行ファイル名）を調べる。 */
interface AppProbe {
    /** キー入力が届くウィンドウ（前面のウィンドウ）の実行ファイル名。分からなければ null。 */
    fun foregroundApp(): String?

    /** ホイール入力が届くウィンドウ（マウスカーソルの下のウィンドウ）の実行ファイル名。分からなければ null。 */
    fun appUnderCursor(): String?
}

/** Windows 以外で使う。何も分からない。 */
object NoAppProbe : AppProbe {
    override fun foregroundApp(): String? = null

    override fun appUnderCursor(): String? = null
}

class Win32AppProbe : AppProbe {
    override fun foregroundApp(): String? = exeNameOf(User32.INSTANCE.GetForegroundWindow())

    override fun appUnderCursor(): String? {
        val point = WinDef.POINT()
        if (!User32.INSTANCE.GetCursorPos(point)) return null
        val hwnd = User32Ext.INSTANCE.WindowFromPoint(WinDef.POINT.ByValue(point.x, point.y)) ?: return null
        // 子ウィンドウ（キャンバスなど）からトップレベルのウィンドウにさかのぼる
        val root = User32.INSTANCE.GetAncestor(hwnd, WinUser.GA_ROOT) ?: hwnd
        return exeNameOf(root)
    }

    private fun exeNameOf(hwnd: WinDef.HWND?): String? {
        if (hwnd == null) return null
        val pid = IntByReference()
        User32.INSTANCE.GetWindowThreadProcessId(hwnd, pid)
        if (pid.value == 0) return null
        // 管理者権限のプロセスでも、この権限なら名前は取れる
        val process = Kernel32.INSTANCE.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid.value) ?: return null
        try {
            val buffer = CharArray(1024)
            val size = IntByReference(buffer.size)
            if (!Kernel32.INSTANCE.QueryFullProcessImageName(process, 0, buffer, size)) return null
            return String(buffer, 0, size.value).substringAfterLast('\\')
        } finally {
            Kernel32.INSTANCE.CloseHandle(process)
        }
    }

    private companion object {
        const val PROCESS_QUERY_LIMITED_INFORMATION = 0x1000
    }
}

/** jna-platform の User32 に入っていない API。 */
@Suppress("FunctionName")
internal interface User32Ext : StdCallLibrary {
    fun WindowFromPoint(point: WinDef.POINT.ByValue): WinDef.HWND?

    companion object {
        val INSTANCE: User32Ext = Native.load("user32", User32Ext::class.java, W32APIOptions.DEFAULT_OPTIONS)
    }
}

/**
 * 入力を送ってよいアプリかどうか。実行ファイル名に targets のどれかが含まれていればよい（大文字小文字は区別しない）。
 * targets が空なら、どのアプリにも送る。
 */
class AppFilter(targets: List<String>) {
    val targets: List<String> = targets.map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    fun allows(exeName: String?): Boolean = targets.isEmpty() || match(exeName) != null

    /** 実行ファイル名に合う targets の要素。合わなければ null。 */
    fun match(exeName: String?): String? {
        val name = exeName?.lowercase() ?: return null
        return targets.firstOrNull { name.contains(it) }
    }
}
