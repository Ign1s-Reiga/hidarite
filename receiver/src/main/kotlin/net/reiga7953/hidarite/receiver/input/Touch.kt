package net.reiga7953.hidarite.receiver.input

enum class TouchPhase { DOWN, MOVE, UP }

/** 疑似タッチの指 1 本分。座標は仮想画面（全モニターをまとめたもの）上のピクセル。 */
data class TouchContact(val id: Int, val x: Int, val y: Int, val phase: TouchPhase)

/**
 * 疑似タッチを置く場所。
 * (anchorX, anchorY) を 2 本の指の真ん中にし、指は left〜right・top〜bottom（right と bottom は含まない）の内側に収める。
 */
data class TouchArea(
    val anchorX: Int,
    val anchorY: Int,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)
