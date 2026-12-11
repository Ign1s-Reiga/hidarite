package net.reiga7953.hidarite.profile

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import net.reiga7953.hidarite.layout.Layout
import net.reiga7953.hidarite.layout.Layouts

/**
 * プロファイル。ボタン・つまみ・帯などの割り当てに名前を付け、使うアプリと結び付けたもの。
 * 受信アプリ（PC）に保存し、前面のアプリに合うものを iPad に送る。
 */
@Serializable
data class LayoutProfile(
    val name: String,
    /**
     * このプロファイルを使うアプリ。前面のアプリの実行ファイル名にこの文字列が含まれていれば当てはまる（大文字と小文字は区別しない）。
     * 空なら、どのプロファイルにも当てはまらないアプリで使う「共通」のプロファイルになる。
     */
    val apps: List<String> = emptyList(),
    val layout: Layout,
) {
    fun matches(app: String?): Boolean {
        val target = app?.lowercase() ?: return false
        return apps.any { it.isNotBlank() && target.contains(it.trim().lowercase()) }
    }
}

object LayoutProfiles {
    /** 受信アプリを初めて起動したときに作るプロファイル。 */
    val defaults: List<LayoutProfile> = listOf(
        LayoutProfile(name = "クリスタ", apps = listOf("clipstudiopaint"), layout = Layouts.standard),
        LayoutProfile(name = "共通", apps = emptyList(), layout = Layouts.standard),
    )

    /**
     * 前面のアプリに合うプロファイルを選ぶ。
     * 先に並んでいるものほど優先し、どれにも当てはまらなければ apps が空の「共通」を、それも無ければ先頭を返す。
     */
    fun pick(profiles: List<LayoutProfile>, app: String?): LayoutProfile? =
        profiles.firstOrNull { it.matches(app) }
            ?: profiles.firstOrNull { it.apps.isEmpty() }
            ?: profiles.firstOrNull()

    /** 保存用の JSON（人が読み書きしやすいよう整形する）。 */
    fun toJson(profiles: List<LayoutProfile>): String = fileJson.encodeToString(ListSerializer(LayoutProfile.serializer()), profiles)

    /** 保存した JSON を読む。形が合わなければ例外を投げる。 */
    fun fromJson(text: String): List<LayoutProfile> = fileJson.decodeFromString(ListSerializer(LayoutProfile.serializer()), text)

    private val fileJson = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
}
