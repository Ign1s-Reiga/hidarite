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
    /**
     * クリスタのクイックアクセスの項目の名前（クリスタに表示されている名前）。
     * クリスタにコンパニオンモードでつないでいて前面がクリスタなら、chord の代わりにこの項目を実行する（TAP のときだけ）。
     */
    val quickAccess: String? = null,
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

/** つまみで直接変える値。クリスタにコンパニオンモードでつないでいるときに使う。 */
@Serializable
enum class AdjustTarget(val wire: String) {
    /** ブラシサイズ。小数の細かさで変える。 */
    BRUSH_SIZE("size"),

    /** ツールの不透明度。 */
    OPACITY("opacity"),
    ;

    companion object {
        fun fromWire(value: String): AdjustTarget? = entries.firstOrNull { it.wire == value }
    }
}

/** つまみ（ダイヤル）。回した角度を、一定角度ごとのキー入力に変える。 */
@Serializable
data class KnobBinding(
    val label: String,
    /** この角度だけ回すごとに 1 回キーを送る。 */
    val stepDeg: Float,
    /** 時計回りに回したときのキー。空なら何も送らない。 */
    val positive: String,
    val negative: String,
    /**
     * クリスタにコンパニオンモードでつないでいて、前面がクリスタのときは、キーの代わりにこの値を直接変える。
     * つないでいないときは positive / negative のキーを送る。
     */
    val adjust: AdjustTarget? = null,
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
    /** 2 つ目のつまみ。 */
    val secondKnob: KnobBinding? = null,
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
            adjust = AdjustTarget.BRUSH_SIZE,
        ),
        // 不透明度はクリスタにつないでいるときだけ効く（既定のショートカットが無いので、キーは送らない）
        secondKnob = KnobBinding(
            label = "不透明度",
            stepDeg = 10f,
            positive = "",
            negative = "",
            adjust = AdjustTarget.OPACITY,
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
