package net.reiga7953.hidarite.receiver.input

/**
 * OS に入力を流す先。今はキーとホイールだけ。
 *
 * TODO: InjectSyntheticPointerInput でタッチを合成する実装を足す
 *       （iPad の 2 本指の動きを、描画ソフト上のピンチ・回転としてそのまま流す）
 */
interface InputSink {
    fun keyDown(vk: Int)

    fun keyUp(vk: Int)

    /** delta は 120 で 1 段。縦は正で上、横は正で右へスクロール。 */
    fun wheel(delta: Int, horizontal: Boolean)
}

/** Windows 以外（WSL2 での開発中など）で使う。何も送らずにログに出す。 */
class LoggingInputSink(private val log: (String) -> Unit) : InputSink {
    override fun keyDown(vk: Int) = log("keyDown 0x%02X".format(vk))

    override fun keyUp(vk: Int) = log("keyUp   0x%02X".format(vk))

    override fun wheel(delta: Int, horizontal: Boolean) =
        log("wheel ${if (horizontal) "横" else "縦"} $delta")
}
