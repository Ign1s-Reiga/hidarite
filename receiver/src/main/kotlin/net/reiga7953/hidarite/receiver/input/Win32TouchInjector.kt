package net.reiga7953.hidarite.receiver.input

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions

/**
 * InjectSyntheticPointerInput でタッチを合成する（Windows 10 1809 以降）。
 *
 * 構造体（POINTER_TYPE_INFO）は共用体を含むので、JNA の Structure ではなくオフセットを決め打ちで書く。
 * 64 ビット版の Windows・JVM だけに対応する。
 */
internal class Win32TouchInjector(private val log: (String) -> Unit) {
    @Suppress("FunctionName")
    private interface PointerApi : StdCallLibrary {
        fun CreateSyntheticPointerDevice(pointerType: Int, maxCount: Int, mode: Int): Pointer?

        fun InjectSyntheticPointerInput(device: Pointer, pointerInfo: Pointer, count: Int): Boolean
    }

    private val api: PointerApi? = try {
        Native.load("user32", PointerApi::class.java, W32APIOptions.DEFAULT_OPTIONS)
    } catch (e: Throwable) {
        null
    }

    private var device: Pointer? = null
    private var unavailable = false
    private var lastError: Int? = null

    /** 疑似タッチが使えるか。最初に呼ばれたときにデバイスを作る。 */
    fun available(): Boolean = ensureDevice() != null

    fun inject(contacts: List<TouchContact>) {
        if (contacts.isEmpty()) return
        val device = ensureDevice() ?: return
        val memory = Memory((TYPE_INFO_SIZE * contacts.size).toLong()).apply { clear() }
        contacts.forEachIndexed { i, contact -> write(memory, i * TYPE_INFO_SIZE.toLong(), contact) }
        val ok = try {
            api!!.InjectSyntheticPointerInput(device, memory, contacts.size)
        } catch (e: Throwable) {
            log("疑似タッチを送れませんでした: ${e.message}")
            false
        }
        if (ok) {
            lastError = null
            return
        }
        val error = Native.getLastError()
        // 同じエラーは 1 回だけ知らせる
        if (error != lastError) {
            lastError = error
            log("疑似タッチを送れませんでした（エラー $error）。描画ソフトが管理者権限で動いていないか確認してください")
        }
    }

    private fun ensureDevice(): Pointer? {
        device?.let { return it }
        if (unavailable) return null
        val created = try {
            if (Native.POINTER_SIZE != 8) null else api?.CreateSyntheticPointerDevice(PT_TOUCH, MAX_CONTACTS, POINTER_FEEDBACK_NONE)
        } catch (e: Throwable) {
            null
        }
        if (created == null) {
            unavailable = true
            log("疑似タッチが使えません（64 ビット版の Windows 10 1809 以降が必要です）")
            return null
        }
        device = created
        return created
    }

    private fun write(memory: Memory, base: Long, contact: TouchContact) {
        val flags = when (contact.phase) {
            TouchPhase.DOWN -> POINTER_FLAG_DOWN or POINTER_FLAG_INRANGE or POINTER_FLAG_INCONTACT
            TouchPhase.MOVE -> POINTER_FLAG_UPDATE or POINTER_FLAG_INRANGE or POINTER_FLAG_INCONTACT
            TouchPhase.UP -> POINTER_FLAG_UP
        }
        // POINTER_TYPE_INFO
        memory.setInt(base, PT_TOUCH)
        // POINTER_TYPE_INFO.touchInfo.pointerInfo（共用体は 8 バイト境界から）
        val info = base + 8
        memory.setInt(info + 0, PT_TOUCH) // pointerType
        memory.setInt(info + 4, contact.id) // pointerId
        memory.setInt(info + 12, flags) // pointerFlags
        memory.setInt(info + 32, contact.x) // ptPixelLocation
        memory.setInt(info + 36, contact.y)
        memory.setInt(info + 48, contact.x) // ptPixelLocationRaw
        memory.setInt(info + 52, contact.y)
        // POINTER_TOUCH_INFO の残り（pointerInfo は 96 バイト）
        val touch = info + 96
        memory.setInt(touch + 0, 0) // touchFlags
        memory.setInt(touch + 4, TOUCH_MASK_CONTACTAREA or TOUCH_MASK_ORIENTATION or TOUCH_MASK_PRESSURE)
        memory.setInt(touch + 8, contact.x - CONTACT_HALF) // rcContact
        memory.setInt(touch + 12, contact.y - CONTACT_HALF)
        memory.setInt(touch + 16, contact.x + CONTACT_HALF)
        memory.setInt(touch + 20, contact.y + CONTACT_HALF)
        memory.setInt(touch + 40, 90) // orientation
        memory.setInt(touch + 44, if (contact.phase == TouchPhase.UP) 0 else 512) // pressure（0〜1024）
    }

    private companion object {
        const val PT_TOUCH = 2
        const val MAX_CONTACTS = 2
        const val POINTER_FEEDBACK_NONE = 3

        /** sizeof(POINTER_TYPE_INFO)（64 ビット）。 */
        const val TYPE_INFO_SIZE = 152

        const val POINTER_FLAG_INRANGE = 0x00000002
        const val POINTER_FLAG_INCONTACT = 0x00000004
        const val POINTER_FLAG_DOWN = 0x00010000
        const val POINTER_FLAG_UPDATE = 0x00020000
        const val POINTER_FLAG_UP = 0x00040000

        const val TOUCH_MASK_CONTACTAREA = 0x00000001
        const val TOUCH_MASK_ORIENTATION = 0x00000002
        const val TOUCH_MASK_PRESSURE = 0x00000004

        /** 指が触れている範囲の半分の大きさ（ピクセル）。 */
        const val CONTACT_HALF = 4
    }
}
