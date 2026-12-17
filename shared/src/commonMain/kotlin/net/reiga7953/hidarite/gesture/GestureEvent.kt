package net.reiga7953.hidarite.gesture

sealed interface GestureEvent {
    /** 指を動かさずに素早く離した。fingers は同時に置かれていた指の最大数。 */
    data class Tap(val fingers: Int) : GestureEvent

    /**
     * 2 本指の変形。値はすべて前回のイベントからの差分。
     * scale は拡大率（1 で変化なし）、rotationDeg は時計回りが正。
     */
    data class Transform(
        val scale: Float,
        val rotationDeg: Float,
        val panX: Float,
        val panY: Float,
    ) : GestureEvent

    /** 2 本指の変形が終わった（指が 2 本未満になった）。 */
    data object TransformEnd : GestureEvent

    /** 1 本指のドラッグ。前回からの差分。 */
    data class Drag(val dx: Float, val dy: Float) : GestureEvent

    /** 1 本指のドラッグが終わった。 */
    data object DragEnd : GestureEvent
}

data class GestureConfig(
    /** タップとみなす最大の時間（最初の指を置いてから最後の指を離すまで）。 */
    val tapMaxMs: Long = 300,
    /** タップとみなす最大の移動量。 */
    val tapSlopPx: Float = 12f,
    /** 2 本指の拡大縮小・移動が始まるまでの遊び。 */
    val transformSlopPx: Float = 10f,
    /** 2 本指の回転が始まるまでの遊び（度）。 */
    val rotateSlopDeg: Float = 6f,
    /** 1 本指のドラッグが始まるまでの遊び。 */
    val dragSlopPx: Float = 8f,
    /** 2 本の指の間がこれより狭いあいだは、拡大縮小と回転を流さない（移動だけ流す）。 */
    val minSpreadPx: Float = 30f,
    /**
     * true にすると、2 本指の操作は最初に大きく動いた成分（拡大縮小・回転・移動のどれか）だけを流す。
     * false なら全部同時に流す（ibisPaint と同じ感覚）。
     */
    val lockToDominant: Boolean = false,
    /**
     * true にすると、2 本指の操作は「移動だけ」か「拡大縮小と回転」のどちらかになる（動き始めで決める）。
     * 移動は手のひらツール（Space）＋ドラッグで送るので、Ctrl+ホイールの拡大縮小などと混ざらないようにする。
     * lockToDominant が true ならそちらが優先される。
     */
    val panExclusive: Boolean = true,
)
