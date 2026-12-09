package net.reiga7953.hidarite

/**
 * iPad 側（Web 版・iOS 版）で変えられる設定。保存は各クライアントに任せる
 * （Web 版は localStorage、iOS 版は UserDefaults）。
 */
data class ClientSettings(
    /** 指をこの角度だけ回すごとに、キャンバスを 1 回回転させる。 */
    val rotateStepDeg: Float = DEFAULT_ROTATE_STEP_DEG,
) {
    /** 範囲外の値を範囲内に収めたもの。 */
    fun normalized(): ClientSettings = copy(
        rotateStepDeg = rotateStepDeg.coerceIn(MIN_ROTATE_STEP_DEG, MAX_ROTATE_STEP_DEG),
    )

    companion object {
        const val DEFAULT_ROTATE_STEP_DEG = 15f
        const val MIN_ROTATE_STEP_DEG = 3f
        const val MAX_ROTATE_STEP_DEG = 90f
    }
}
