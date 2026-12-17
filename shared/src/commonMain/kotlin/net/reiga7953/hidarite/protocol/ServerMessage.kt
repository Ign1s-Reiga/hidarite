package net.reiga7953.hidarite.protocol

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.reiga7953.hidarite.profile.LayoutProfile

/**
 * PC → iPad に流すメッセージ。1 メッセージ = 1 行のテキストで、先頭の語で種類を分け、残りは JSON。
 *
 * ```
 * profiles {"names":["クリスタ","共通"],"current":{...},"auto":true,"app":"clipstudiopaint.exe"}
 * csp {"state":"CONNECTED"}
 * ```
 */
sealed interface ServerMessage {
    /** プロファイルの今の状態。接続した直後と、切り替わったとき・中身が変わったときに送る。 */
    @Serializable
    data class Profiles(
        /** 選べるプロファイルの名前（並び順どおり）。 */
        val names: List<String>,
        /** 今使っているプロファイル。 */
        val current: LayoutProfile,
        /** true なら前面のアプリに合わせて自動で切り替えている。false なら iPad で選んだものに固定している。 */
        val auto: Boolean,
        /** 前面のアプリの実行ファイル名（表示用）。分からなければ null。 */
        val app: String? = null,
    ) : ServerMessage

    /** クリスタのコンパニオンモードとのつながり方。接続した直後と、変わったときに送る。 */
    @Serializable
    data class CompanionStatus(val state: CompanionState) : ServerMessage

    fun encode(): String = when (this) {
        is Profiles -> "profiles " + wireJson.encodeToString(Profiles.serializer(), this)
        is CompanionStatus -> "csp " + wireJson.encodeToString(CompanionStatus.serializer(), this)
    }
}

/** 受信アプリとクリスタ（コンパニオンモード）のつながり方。 */
@Serializable
enum class CompanionState {
    /** まだクリスタの QR コードを読んでいない。 */
    UNPAIRED,

    /** つないでいるところ。 */
    CONNECTING,

    CONNECTED,

    /** 切れたので、つなぎ直しているところ。 */
    RETRYING,

    /** つなぎ直せない（クリスタで「スマートフォンと接続」を開き直したなど）。QR コードを読み直す必要がある。 */
    EXPIRED,
}

/** Swift からは interface の companion を呼びにくいので、読み取りは object に置く。 */
object ServerMessages {
    /** 1 行を読む。知らない種類や壊れた行なら null。 */
    fun decode(line: String): ServerMessage? {
        val kind = line.substringBefore(' ')
        val body = line.substringAfter(' ', "")
        return when (kind) {
            "profiles" -> runCatching { wireJson.decodeFromString(ServerMessage.Profiles.serializer(), body) }.getOrNull()
            "csp" -> runCatching { wireJson.decodeFromString(ServerMessage.CompanionStatus.serializer(), body) }.getOrNull()
            else -> null
        }
    }
}

internal val wireJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}
