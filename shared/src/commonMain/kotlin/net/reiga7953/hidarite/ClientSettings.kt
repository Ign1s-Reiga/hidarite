package net.reiga7953.hidarite

/**
 * iPad 側（Web 版・iOS 版）で変えられる設定。保存は各クライアントに任せる
 * （Web 版は localStorage、iOS 版は UserDefaults）。
 */
data class ClientSettings(
    /** 指をこの角度だけ回すごとに、キャンバスを 1 回回転させる。 */
    val rotateStepDeg: Float = DEFAULT_ROTATE_STEP_DEG,
    /** 2 本指で動かした距離の何倍だけキャンバスを動かすか。 */
    val panSpeed: Float = DEFAULT_PAN_SPEED,
    /**
     * true なら 2 本指の操作をショートカットではなく疑似タッチとして送る。
     * 拡大縮小・回転・移動が同時に効き、回転も刻まずに送る。
     */
    val touchGestures: Boolean = DEFAULT_TOUCH_GESTURES,
) {
    /** 範囲外の値を範囲内に収めたもの。 */
    fun normalized(): ClientSettings = copy(
        rotateStepDeg = rotateStepDeg.coerceIn(MIN_ROTATE_STEP_DEG, MAX_ROTATE_STEP_DEG),
        panSpeed = panSpeed.coerceIn(MIN_PAN_SPEED, MAX_PAN_SPEED),
    )

    companion object {
        const val DEFAULT_ROTATE_STEP_DEG = 15f
        const val MIN_ROTATE_STEP_DEG = 3f
        const val MAX_ROTATE_STEP_DEG = 90f

        const val DEFAULT_PAN_SPEED = 1.5f
        const val MIN_PAN_SPEED = 0.5f
        const val MAX_PAN_SPEED = 4f

        const val DEFAULT_TOUCH_GESTURES = true
    }
}
