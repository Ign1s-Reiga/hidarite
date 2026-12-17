package net.reiga7953.hidarite.receiver.csp

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import net.reiga7953.hidarite.layout.AdjustTarget
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.max

/**
 * クリスタに直接頼む操作。頼めなかったとき（つないでいない、前面がクリスタでないなど）は false を返し、
 * 呼び出し側はキー操作などに戻す。
 */
interface ClipStudioRemote {
    /** つまみ steps 回分（時計回りが正）だけ値を変える。 */
    fun adjust(target: AdjustTarget, steps: Int): Boolean

    /** クイックアクセスの項目を、クリスタに表示されている名前で指して実行する。 */
    fun quickAccess(name: String): Boolean
}

/** クリスタにつながないとき（テストや Windows 以外）。 */
object NoClipStudioRemote : ClipStudioRemote {
    override fun adjust(target: AdjustTarget, steps: Int) = false

    override fun quickAccess(name: String) = false
}

/**
 * コンパニオンモードでクリスタに頼む。前面がクリスタのときだけ使う（ほかのアプリを使っている間にクリスタの設定を変えないように）。
 * @param isClipStudioInFront 前面のアプリがクリスタか
 */
class ClipStudioActions(
    private val companion: CspCompanion,
    private val log: (String) -> Unit = {},
    private val isClipStudioInFront: () -> Boolean,
) : ClipStudioRemote {
    // クイックアクセスの項目。つないだときに読み、名前が見つからなければ読み直す
    private var quickAccessFor: CompanionClient? = null
    private var quickAccessItems: List<JsonObject> = emptyList()

    // 今のツールの値。つまみを回し続けている間は、毎回クリスタに聞かずにこれを使う
    private var toolFor: CompanionClient? = null
    private var toolSyncedAt = 0L
    private var brushSize: Double? = null
    private var alphaPercent: Int? = null
    private var lengthUnit: String? = null

    @Synchronized
    override fun adjust(target: AdjustTarget, steps: Int): Boolean {
        if (!isClipStudioInFront()) return false
        val client = companion.client() ?: return false
        val now = System.currentTimeMillis()
        if (client !== toolFor || now - toolSyncedAt > TOOL_STATE_MAX_AGE_MS) syncTool(client, now)
        when (target) {
            AdjustTarget.BRUSH_SIZE -> {
                // ブラシサイズの無いツールなら何もしない
                val current = brushSize ?: return client === toolFor
                val next = BrushSizeSteps.step(current, steps, lengthUnit)
                if (client.request("SetBrushSize", JsonPrimitive(next), SET_TIMEOUT_MS) == null) return false
                brushSize = next
            }
            AdjustTarget.OPACITY -> {
                val current = alphaPercent ?: return client === toolFor
                val next = (current + steps * OPACITY_STEP_PERCENT).coerceIn(0, 100)
                if (client.request("SetAlpha", JsonPrimitive(next), SET_TIMEOUT_MS) == null) return false
                alphaPercent = next
            }
        }
        return true
    }

    @Synchronized
    override fun quickAccess(name: String): Boolean {
        if (!isClipStudioInFront()) return false
        val client = companion.client() ?: return false
        val item = findQuickAccessItem(client, name) ?: run {
            log("クリスタのクイックアクセスに「$name」が見つからないので、代わりのキーを送ります")
            return false
        }
        val detail = QuickAccessItems.commandFor(item) ?: return false
        return client.request("DoQuickAccess", detail, QUICK_ACCESS_TIMEOUT_MS) != null
    }

    /** つないだとき（つなぎ直したときも）に呼ぶ。クイックアクセスの項目を読んで、名前をログに出す（プロファイルに書くときの参考に）。 */
    @Synchronized
    fun onConnected(client: CompanionClient) {
        loadQuickAccess(client)
        val names = quickAccessItems.mapNotNull(QuickAccessItems::nameOf).distinct()
        if (names.isNotEmpty()) log("クリスタのクイックアクセスの項目: ${names.joinToString("、")}")
    }

    private fun findQuickAccessItem(client: CompanionClient, name: String): JsonObject? {
        fun find() = quickAccessItems.firstOrNull { QuickAccessItems.nameOf(it) == name.trim() }
        if (client === quickAccessFor) find()?.let { return it }
        // クリスタ側でクイックアクセスを並べ替えたかもしれないので、読み直して探す
        loadQuickAccess(client)
        return find()
    }

    private fun loadQuickAccess(client: CompanionClient) {
        val reply = client.request("GetQuickAccessData", null, QUICK_ACCESS_TIMEOUT_MS) ?: return
        quickAccessItems = QuickAccessItems.flatten(parseJson(reply.detail))
        quickAccessFor = client
    }

    /** 今のツールのブラシサイズと不透明度をクリスタに聞く。聞けなければ前の値のまま。 */
    private fun syncTool(client: CompanionClient, now: Long) {
        if (client !== toolFor) {
            brushSize = null
            alphaPercent = null
            lengthUnit = null
        }
        // 前回から変わったところだけが返ってくることがあるので、わざと古い値を伝えて全部返してもらう
        val reply = client.request("SyncColorCircleUIState", STALE_TOOL_STATE, SET_TIMEOUT_MS) ?: return
        val body = parseJson(reply.detail) as? JsonObject ?: return
        fun field(name: String) = body[name] as? JsonPrimitive
        val sizeAvailable = field("IsToolBrushSizeAvailable")?.booleanOrNull
        val alphaAvailable = field("IsToolAlphaAvailable")?.booleanOrNull
        field("CurrentToolBrushSize")?.doubleOrNull?.takeIf { it > 0 }?.let { brushSize = it }
        field("CurrentToolAlphaPercent")?.intOrNull?.let { alphaPercent = it }
        field("LengthUnitKind")?.contentOrNull?.let { lengthUnit = it }
        if (sizeAvailable == false) brushSize = null
        if (alphaAvailable == false) alphaPercent = null
        toolFor = client
        toolSyncedAt = now
    }

    private companion object {
        /** これより前に聞いた値は、ペンやキーで変えられているかもしれないので聞き直す。 */
        const val TOOL_STATE_MAX_AGE_MS = 500L
        const val SET_TIMEOUT_MS = 500L
        const val QUICK_ACCESS_TIMEOUT_MS = 2000L

        /** 不透明度は 1 回分でこれだけ変える（%）。 */
        const val OPACITY_STEP_PERCENT = 2

        val STALE_TOOL_STATE = JsonObject(
            mapOf(
                "IsManipulating" to JsonPrimitive(false),
                "IsToolBrushSizeAvailable" to JsonPrimitive(false),
                "IsToolAlphaAvailable" to JsonPrimitive(false),
                "CurrentToolBrushSize" to JsonPrimitive(0),
                "CurrentToolAlphaPercent" to JsonPrimitive(-1),
            ),
        )
    }
}

/** クイックアクセスの項目（GetQuickAccessData の ToolBarData の中の、ItemShowName を持つもの）の扱い。 */
object QuickAccessItems {
    /** 入れ子になった項目の並びを平らにする。 */
    fun flatten(element: JsonElement?): List<JsonObject> = when (element) {
        is JsonObject -> if ("ItemShowName" in element) listOf(element) else element.values.flatMap(::flatten)
        is JsonArray -> element.flatMap(::flatten)
        else -> emptyList()
    }

    fun nameOf(item: JsonObject): String? = (item["ItemShowName"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    /** 項目を実行する DoQuickAccess の中身。種類が分からなければ null。 */
    fun commandFor(item: JsonObject): JsonObject? {
        fun field(name: String) = item[name] ?: JsonPrimitive("")
        val fields = when ((item["ItemIDType"] as? JsonPrimitive)?.contentOrNull) {
            "Tool" -> mapOf("ItemType" to JsonPrimitive("Tool"), "ItemToolUuid" to field("ItemIDToolUuid"))
            "Command" -> mapOf(
                "ItemType" to JsonPrimitive("Command"),
                "ItemCommandType" to field("ItemIDCommandType"),
                "ItemCommandName" to field("ItemIDCommandName"),
            )
            "DrawColor" -> mapOf(
                "ItemType" to JsonPrimitive("DrawColor"),
                "ItemDrawColorR" to field("ItemDrawColorR"),
                "ItemDrawColorG" to field("ItemDrawColorG"),
                "ItemDrawColorB" to field("ItemDrawColorB"),
                "ItemDrawColorIsTransparent" to (item["ItemIsDrawColorTransparent"] ?: JsonPrimitive(false)),
            )
            else -> return null
        }
        return JsonObject(fields)
    }
}

/** ブラシサイズの 1 回分の変え方。 */
object BrushSizeSteps {
    /** 1 回分で今のサイズのこの割合だけ変える。大きいサイズでも小さいサイズでも、同じ感覚で回せるように。 */
    const val RATIO = 0.04

    /**
     * steps 回分変えたサイズ。ピクセルなら 0.1、ミリなどなら 0.01 の細かさに丸め、1 回で少なくともその細かさだけは変える。
     * @param unit クリスタの長さの単位（`px` など）。分からなければピクセルとみなす
     */
    fun step(current: Double, steps: Int, unit: String?): Double {
        val digits = if (unit == null || unit == "px") 1 else 2
        val resolution = if (digits == 1) 0.1 else 0.01
        var size = current
        repeat(abs(steps)) {
            val delta = max(size * RATIO, resolution)
            size = round(if (steps > 0) size + delta else size - delta, digits).coerceAtLeast(resolution)
        }
        return size
    }

    private fun round(value: Double, digits: Int): Double = BigDecimal(value).setScale(digits, RoundingMode.HALF_UP).toDouble()
}
