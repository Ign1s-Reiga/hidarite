package net.reiga7953.hidarite.layout

import kotlinx.serialization.Serializable

@Serializable
enum class ButtonMode {
    /** 押した瞬間に 1 回送る。 */
    TAP,

    /** 押している間だけキーを押しっぱなしにする（スポイトや手のひらツールの一時切り替え向け）。 */
    HOLD,
}

@Serializable
data class ButtonSpec(
    val label: String,
    val chord: String,
    val mode: ButtonMode = ButtonMode.TAP,
)

@Serializable
enum class Axis { HORIZONTAL, VERTICAL }

/** 1 本指ドラッグを、一定距離ごとのキー入力に変える（ブラシサイズの増減など）。 */
@Serializable
data class DragBinding(
    val axis: Axis,
    val stepPx: Float,
    /** 右（横）または上（縦）に動かしたときのキー。 */
    val positive: String,
    val negative: String,
)

/** つまみ（ダイヤル）。回した角度を、一定角度ごとのキー入力に変える。 */
@Serializable
data class KnobBinding(
    val label: String,
    /** この角度だけ回すごとに 1 回キーを送る。 */
    val stepDeg: Float,
    /** 時計回りに回したときのキー。 */
    val positive: String,
    val negative: String,
)

/** 縦になぞる帯（スクロールホイールの代わり）。なぞった距離を、一定距離ごとのキー入力に変える。 */
@Serializable
data class StripBinding(
    val label: String,
    /** この距離（ポイント）だけなぞるごとに 1 回キーを送る。 */
    val stepPx: Float,
    /** 上へなぞったときのキー。 */
    val up: String,
    /** 下へなぞったときのキー。 */
    val down: String,
)

@Serializable
data class Layout(
    val buttons: List<ButtonSpec>,
    /** 何本指タップで何を送るか。 */
    val tapBindings: Map<Int, String> = emptyMap(),
    val drag: DragBinding? = null,
    val knob: KnobBinding? = null,
    val strip: StripBinding? = null,
)

object Layouts {
    /**
     * 既定の配置。キーはクリスタの既定ショートカットを想定している。
     * ibisPaint の Windows 版で使うときは、向こうのショートカットに合わせて書き換えること。
     */
    val standard: Layout = Layout(
        buttons = listOf(
            ButtonSpec("ペン", "p"),
            ButtonSpec("消しゴム", "e"),
            ButtonSpec("スポイト", "alt", ButtonMode.HOLD),
            ButtonSpec("手のひら", "space", ButtonMode.HOLD),
            ButtonSpec("直線", "shift", ButtonMode.HOLD),
            ButtonSpec("選択解除", "ctrl+d"),
            ButtonSpec("取り消し", "ctrl+z"),
            ButtonSpec("やり直し", "ctrl+y"),
            ButtonSpec("保存", "ctrl+s"),
        ),
        tapBindings = mapOf(
            2 to "ctrl+z",
            3 to "ctrl+y",
        ),
        // 1 本指ドラッグは今は何も割り当てない（ブラシサイズはつまみに移した）
        drag = null,
        knob = KnobBinding(
            label = "ブラシサイズ",
            // 細かめにして、回し始めの反応を早くする
            stepDeg = 10f,
            positive = "]",
            negative = "[",
        ),
        // レイヤーパレットの並びと同じく、上へなぞると上のレイヤー
        strip = StripBinding(
            label = "レイヤー",
            stepPx = 34f,
            up = "alt+]",
            down = "alt+[",
        ),
    )
}
