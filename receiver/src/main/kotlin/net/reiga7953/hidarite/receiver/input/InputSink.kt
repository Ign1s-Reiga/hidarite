package net.reiga7953.hidarite.receiver.input

/**
 * OS に入力を流す先。キー、ホイール、マウスの左ボタンでのドラッグ。
 *
 * TODO: InjectSyntheticPointerInput でタッチを合成する実装を足す
 *       （iPad の 2 本指の動きを、描画ソフト上のピンチ・回転としてそのまま流す）
 */
interface InputSink {
    fun keyDown(vk: Int)

    fun keyUp(vk: Int)

    /** delta は 120 で 1 段。縦は正で上、横は正で右へスクロール。 */
    fun wheel(delta: Int, horizontal: Boolean)

    /**
     * 今のマウスカーソルの位置で左ボタンを押す（手のひらツールでキャンバスを掴む）。
     * 送ってはいけないウィンドウの上なら何もせず false を返す。
     */
    fun beginDrag(): Boolean

    /** 左ボタンを押したまま、画面のピクセル単位で動かす。 */
    fun dragBy(dx: Double, dy: Double)

    /** 左ボタンを離して、マウスカーソルをドラッグを始めた位置に戻す。ドラッグ中でなければ何もしない。 */
    fun endDrag()
}

/** Windows 以外（WSL2 での開発中など）で使う。何も送らずにログに出す。 */
class LoggingInputSink(private val log: (String) -> Unit) : InputSink {
    override fun keyDown(vk: Int) = log("keyDown 0x%02X".format(vk))

    override fun keyUp(vk: Int) = log("keyUp   0x%02X".format(vk))

    override fun wheel(delta: Int, horizontal: Boolean) =
        log("wheel ${if (horizontal) "横" else "縦"} $delta")

    override fun beginDrag(): Boolean {
        log("drag 開始")
        return true
    }

    override fun dragBy(dx: Double, dy: Double) = log("drag %.1f, %.1f".format(dx, dy))

    override fun endDrag() = log("drag 終了")
}
