package net.reiga7953.hidarite.receiver.csp

import net.reiga7953.hidarite.layout.AdjustTarget
import net.reiga7953.hidarite.protocol.CompanionState
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CompanionTest {
    @Test
    fun parsesPairingUrl() {
        FakeClipStudio().use { csp ->
            val pairing = assertNotNull(CompanionPairing.parse(csp.pairingUrl()))
            assertEquals(listOf("127.0.0.1"), pairing.hosts)
            assertEquals(csp.port, pairing.port)
            assertEquals("qr-pass", pairing.password)
            assertEquals("G#1:2022.12", pairing.generation)
            // ログに出してもパスワードは見えない
            assertTrue("qr-pass" !in pairing.toString())
        }
    }

    @Test
    fun rejectsOtherUrls() {
        assertNull(CompanionPairing.parse("https://example.com/rc/ja-jp?s=00"))
        assertNull(CompanionPairing.parse("https://companion.clip-studio.com/rc/ja-jp"))
        assertNull(CompanionPairing.parse("https://companion.clip-studio.com/rc/ja-jp?s=zz"))
        assertNull(CompanionPairing.parse("https://companion.clip-studio.com/rc/ja-jp?s=0011"))
    }

    @Test
    fun framesRoundTripAndSplitAcrossReads() {
        val a = Packet(PacketType.COMMAND, "SetBrushSize", 3, "12.5")
        val b = Packet(PacketType.SUCCESS, "DoQuickAccess", 4, """{"ItemShowName":"ペン"}""")
        val bytes = CompanionFrames.encode(a) + CompanionFrames.encode(b)
        // 途中で切れて届いても、まとめて届いても読める
        val reader = FrameReader()
        val first = reader.feed(bytes.copyOfRange(0, 10))
        val rest = reader.feed(bytes.copyOfRange(10, bytes.size))
        assertEquals(emptyList(), first)
        assertEquals(listOf(a, b), rest)
    }

    @Test
    fun reconnectTokenHasExpectedLength() {
        // 決まり文句は 41 バイトなので、16 進で 82 文字
        assertEquals(82, CompanionCrypto.authToken(CompanionCrypto.RECONNECT_MARKER).length)
    }

    @Test
    fun clientAnswersPushesAndMatchesReplies() {
        FakeClipStudio().use { csp ->
            csp.reply = { if (it.command == "GetServerSelectedTabKind") """{"ServerSelectedTabKind":"Invalid"}""" else null }
            val client = assertNotNull(CompanionClient.connect(listOf("127.0.0.1"), csp.port))
            client.use {
                assertEquals(AuthResult.Ok, it.authenticate("G#1:2022.12", "qr-pass", "next-pass"))
                assertEquals("""{"ServerSelectedTabKind":"Invalid"}""", it.request("GetServerSelectedTabKind")?.detail)

                csp.push("SyncGesturePadUIState", serial = 77)
                waitUntil { csp.received.any { p -> p.type == PacketType.SUCCESS && p.serial == 77L && p.command == "SyncGesturePadUIState" } }
            }
            assertEquals(CompanionCrypto.authToken("next-pass"), csp.nextToken)
        }
    }

    @Test
    fun wrongPasswordIsRejected() {
        FakeClipStudio().use { csp ->
            CompanionClient.connect(listOf("127.0.0.1"), csp.port)!!.use {
                assertEquals(AuthResult.Rejected("PasswordMismatch"), it.authenticate("G#1:2022.12", "old", "next"))
            }
        }
    }

    @Test
    fun pairsSavesSessionAndReconnects() {
        val folder = Files.createTempDirectory("hidarite-csp").toFile()
        val sessionFile = File(folder, "hidarite-csp.json")
        FakeClipStudio().use { csp ->
            val companion = CspCompanion(sessionFile) {}
            assertEquals(CompanionState.UNPAIRED, companion.state)
            companion.start()
            companion.pair(csp.pairingUrl())
            waitUntil { companion.state == CompanionState.CONNECTED }

            // 次につなぎ直すための情報を保存する（QR コードのパスワードではなく、次のパスワード）
            val session = assertNotNull(CompanionSession.load(sessionFile))
            assertEquals(csp.port, session.port)
            assertEquals(CompanionCrypto.authToken(session.password), csp.nextToken)

            // 切れても、保存した情報でつなぎ直す（決まり文句と、前回の次のパスワードで認証が通る）
            csp.dropConnections()
            waitUntil { csp.received.count { it.command == "Authenticate" } >= 2 && companion.state == CompanionState.CONNECTED }
        }
        folder.deleteRecursively()
    }

    @Test
    fun knobsSetBrushSizeAndOpacityThroughCompanion() {
        FakeClipStudio().use { csp ->
            csp.reply = { packet ->
                if (packet.command == "SyncColorCircleUIState") {
                    """{"IsToolBrushSizeAvailable":true,"IsToolAlphaAvailable":true,"CurrentToolBrushSize":10.0,"CurrentToolAlphaPercent":50,"LengthUnitKind":"px"}"""
                } else {
                    null
                }
            }
            val companion = paired(csp)
            var clipStudioInFront = true
            val actions = ClipStudioActions(companion) { clipStudioInFront }
            assertTrue(actions.adjust(AdjustTarget.BRUSH_SIZE, 1))
            assertTrue(actions.adjust(AdjustTarget.BRUSH_SIZE, 1))
            assertTrue(actions.adjust(AdjustTarget.OPACITY, -1))
            assertEquals(listOf("10.4", "10.8"), csp.received.filter { it.command == "SetBrushSize" }.map { it.detail })
            assertEquals(listOf("48"), csp.received.filter { it.command == "SetAlpha" }.map { it.detail })

            // 前面がクリスタでなければ頼まない（呼び出し側がキーに戻す）
            clipStudioInFront = false
            assertFalse(actions.adjust(AdjustTarget.BRUSH_SIZE, 1))
        }
    }

    @Test
    fun quickAccessRunsItemsByTheirShownName() {
        FakeClipStudio().use { csp ->
            csp.reply = { packet ->
                if (packet.command == "GetQuickAccessData") QUICK_ACCESS_DATA else null
            }
            val companion = paired(csp)
            val logs = mutableListOf<String>()
            val actions = ClipStudioActions(companion, { logs += it }) { true }
            actions.onConnected(companion.client()!!)
            assertTrue(logs.any { "Gペン" in it && "取り消し" in it })

            assertTrue(actions.quickAccess("Gペン"))
            assertTrue(actions.quickAccess("取り消し"))
            assertFalse(actions.quickAccess("無い項目"))
            assertEquals(
                listOf(
                    """{"ItemType":"Tool","ItemToolUuid":"uuid-g"}""",
                    """{"ItemType":"Command","ItemCommandType":"basiccommand","ItemCommandName":"undo"}""",
                ),
                csp.received.filter { it.command == "DoQuickAccess" }.map { it.detail },
            )
        }
    }

    @Test
    fun brushSizeStepsAreProportionalAndFine() {
        assertEquals(192.0, BrushSizeSteps.step(200.0, -1, "px"))
        // 小さいサイズでも 0.1 ずつは変わる
        assertEquals(1.1, BrushSizeSteps.step(1.0, 1, "px"))
        assertEquals(0.1, BrushSizeSteps.step(0.1, -1, "px"))
        // ミリなどは 0.01 の細かさ
        assertEquals(0.52, BrushSizeSteps.step(0.5, 1, "mm"))
    }

    private companion object {
        val QUICK_ACCESS_DATA = """
            {"ToolBarData":[{"ItemSetName":"セット 1","ItemSetUuid":"s1","ItemSet":[[[
              {"ItemIDType":"Tool","ItemIDCommandType":"","ItemIDCommandName":"","ItemIDToolUuid":"uuid-g","ItemShowName":"Gペン","ItemIsEnabled":true},
              {"ItemIDType":"Command","ItemIDCommandType":"basiccommand","ItemIDCommandName":"undo","ItemIDToolUuid":"","ItemShowName":"取り消し","ItemIsEnabled":true}
            ]]]}],"ToolBarViewInfo":{"ViewInfoCurrentSetIndex":0,"ViewInfoRemoteControllerSetIndex":0}}
        """.trimIndent().replace("\n", "")
    }

    /** 偽のクリスタにつないだ [CspCompanion]。 */
    private fun paired(csp: FakeClipStudio): CspCompanion {
        val folder = Files.createTempDirectory("hidarite-csp").toFile().apply { deleteOnExit() }
        val companion = CspCompanion(File(folder, "hidarite-csp.json")) {}
        companion.start()
        companion.pair(csp.pairingUrl())
        waitUntil { companion.state == CompanionState.CONNECTED }
        return companion
    }

    private fun waitUntil(timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "待っている状態になりませんでした" }
            Thread.sleep(20)
        }
    }
}
