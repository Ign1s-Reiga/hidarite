package net.reiga7953.hidarite.receiver

import net.reiga7953.hidarite.profile.LayoutProfile
import net.reiga7953.hidarite.profile.LayoutProfiles
import net.reiga7953.hidarite.protocol.ServerMessage
import java.io.File

/**
 * ボタンなどの割り当て（レイアウトのプロファイル）を JSON ファイルに保存しておく場所。
 * ファイルが無ければ既定のプロファイルで作る。読めなかったときは既定のものを使い、ファイルは書き換えない（手で直せるように）。
 */
class LayoutProfileStore(private val file: File, private val log: (String) -> Unit) {
    @Volatile
    var profiles: List<LayoutProfile> = load()
        private set

    private fun load(): List<LayoutProfile> {
        if (!file.isFile) {
            val defaults = LayoutProfiles.defaults
            try {
                file.writeText(LayoutProfiles.toJson(defaults), Charsets.UTF_8)
                log("プロファイルのファイルを作りました: ${file.absolutePath}")
            } catch (e: Exception) {
                log("プロファイルのファイルを作れませんでした: ${e.message}")
            }
            return defaults
        }
        return try {
            LayoutProfiles.fromJson(file.readText(Charsets.UTF_8)).ifEmpty {
                log("プロファイルが 1 つも無いので、既定のプロファイルを使います")
                LayoutProfiles.defaults
            }
        } catch (e: Exception) {
            log("プロファイルのファイルを読めなかったので、既定のプロファイルを使います（ファイルはそのままです）: ${e.message}")
            LayoutProfiles.defaults
        }
    }
}

/**
 * どのプロファイルを使うかを決める。ふだんは前面のアプリに合わせて自動で選び、iPad で選ばれたらそれに固定する。
 * iPad がつなぎ直しても固定は続く（受信アプリを起動し直すと自動に戻る）。
 */
class LayoutProfileSwitcher(private val store: LayoutProfileStore) {
    @Volatile
    private var pinned: String? = null

    /** name が null なら自動に戻す。知らない名前なら自動に戻す。 */
    fun select(name: String?) {
        pinned = name?.takeIf { n -> store.profiles.any { it.name == n } }
    }

    /** 前面のアプリ（実行ファイル名）に対する今の状態。プロファイルが 1 つも無ければ null。 */
    fun state(app: String?): ServerMessage.Profiles? {
        val profiles = store.profiles
        val fixed = pinned?.let { name -> profiles.firstOrNull { it.name == name } }
        val current = fixed ?: LayoutProfiles.pick(profiles, app) ?: return null
        return ServerMessage.Profiles(
            names = profiles.map { it.name },
            current = current,
            auto = fixed == null,
            app = app,
        )
    }
}
