package net.reiga7953.hidarite.receiver.input

/**
 * OS に入力を流す先。キー、ホイール、マウスの左ボタンでのドラッグ、疑似タッチ。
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

    /**
     * 疑似タッチを置く場所（今のマウスカーソルの位置と、そのモニターの範囲）。
     * 送ってはいけないウィンドウの上や、疑似タッチが使えないときは null。
     */
    fun touchArea(): TouchArea?

    /**
     * 疑似タッチの指をこの位置に置いてよいか。指の下が、[touchArea] を決めたときのマウスカーソルの下と
     * 別のウィンドウ（パレットや別のアプリ）なら false。片方の指だけがキャンバスに届くと、描画ソフトには 1 本指に見える。
     */
    fun canTouch(contacts: List<TouchContact>): Boolean = true

    /** 疑似タッチの指を 1 フレーム分まとめて流す。 */
    fun touch(contacts: List<TouchContact>)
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

    override fun touchArea(): TouchArea = TouchArea(960, 540, 0, 0, 1920, 1080)

    override fun touch(contacts: List<TouchContact>) =
        log("touch " + contacts.joinToString { "${it.id}:${it.phase.name.lowercase()}(${it.x}, ${it.y})" })
}
