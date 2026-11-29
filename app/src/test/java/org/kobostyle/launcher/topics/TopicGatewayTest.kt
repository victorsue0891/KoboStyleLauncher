package org.kobostyle.launcher.topics

import android.content.Context
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.kobostyle.launcher.librarian.*
import org.kobostyle.launcher.spirits.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class TopicGatewayTest {
    private lateinit var db: SpiritDatabase
    private lateinit var settings: SpiritSettings
    private var calls = 0
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val request get() = TopicWeb.request("科幻小說", topicFixture())
    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(context, SpiritDatabase::class.java).setDriver(BundledSQLiteDriver()).addCallback(SpiritDatabase.SEARCH).build()
        settings = SpiritSettings(context.getSharedPreferences(java.util.UUID.randomUUID().toString(), 0)).apply {
            enabled = true; savePrice(TopicWeb.MODEL, Price(400_000, 1_600_000, "2026-11-27"))
        }
    }
    @After fun close() { db.close() }
    private fun gateway(transport: CuratorTransport = CuratorTransport { _, _ -> calls++; WireResponse(200, webFixture().put("usage", JSONObject().put("input_tokens", 20).put("output_tokens", 30)).toString()) }) =
        OpenAiGateway(db, settings, transport, today = { LocalDate.of(2026, 11, 27) })
    private suspend fun refused(reason: String, action: suspend () -> Unit) {
        try { action(); fail("Expected $reason") } catch (e: GateFailure) { assertEquals(reason, e.reason) }
    }
    @Test fun webIsOptInAndCancellationAndFeeChangeCannotCharge() = runBlocking {
        val gateway = gateway()
        refused("disabled") { gateway.send("topic_web", request, { "fake" }, { true }) }
        settings.paidTopicWeb = true
        refused("cancelled") { gateway.send("topic_web", request, { error("Key must not be read") }, { false }) }
        refused("settings_changed") { gateway.send("topic_web", request, { "fake" }, { settings.webToolMicros = 20_000; true }) }
        settings.saveBudget(Budget(100, 100, 100))
        refused("budget") { gateway.send("topic_web", request, { "fake" }, { error("Before consent") }) }
        assertEquals(0, calls); assertEquals(0L, db.dao().dayCost("2026-11-27"))
    }
    @Test fun webPreviewAndLedgerIncludeToolAndContentCostsAndCannotBypassToolLimit() = runBlocking {
        settings.paidTopicWeb = true
        var preview: CostPreview? = null
        val gateway = gateway()
        gateway.send("topic_web", request, { "fake" }, { preview = it; true }, "web-test")
        assertEquals(1, calls); assertEquals(10_000L, preview!!.toolMicros)
        assertTrue(preview!!.estimatedInput >= 8000); assertTrue(preview!!.estimatedMicros >= 13_200)
        assertTrue(preview!!.disclosure.contains("合成作者")); assertFalse(preview!!.disclosure.contains("content://"))
        val event = db.dao().event("web-test")!!
        assertEquals("ESTIMATED_WEB", event.status); assertTrue(event.chargedMicros >= preview!!.estimatedMicros)
        assertEquals(event.chargedMicros, db.dao().dayCost("2026-11-27"))
        refused("input_limit") { gateway.send("topic_web", JSONObject(request).put("max_tool_calls", 2).toString(), { "fake" }, { true }) }
        assertEquals(1, calls)
    }
    @Test fun offlineServiceDoesNotReadKeyOrMakeRequests() = runBlocking {
        settings.paidTopics = true; settings.paidTopicWeb = true
        val prefs = AiPreferences(context.getSharedPreferences("topic-ai-test", 0)).apply { save(AiConfig(enabled = true)) }
        val vault = object : KeyVault {
            override fun exists() = true
            override fun read(): String? = error("No key read offline")
            override fun save(value: String) = Unit
            override fun delete() = Unit
        }
        val service = TopicAiService(prefs, vault, settings, gateway(), { false }, { error("No confirmation offline") })
        refused("offline") { service.expand("價值投資") }
        refused("offline") { service.research("科幻小說", topicFixture()) }
        assertEquals(0, calls)
    }
    @Test fun interruptedSearchKeepsReservationWithoutRetry() = runBlocking {
        settings.paidTopicWeb = true
        val started = CompletableDeferred<Unit>()
        val gateway = gateway(CuratorTransport { _, _ -> calls++; started.complete(Unit); awaitCancellation() })
        val job = launch { gateway.send("topic_web", request, { "fake" }, { true }, "interrupted") }
        started.await(); job.cancelAndJoin()
        val event = db.dao().event("interrupted")!!
        assertEquals("UNKNOWN_BILLING", event.status); assertTrue(event.chargedMicros >= 13_200)
        assertEquals(1, calls)
    }
    @Test fun automaticServiceRequiresSeparateOptInAndStillUsesBudgetAndStop() = runBlocking {
        settings.paidTopicWeb = true
        val prefs = AiPreferences(context.getSharedPreferences("topic-auto-test", 0)).apply { save(AiConfig(enabled = true, model = TopicWeb.MODEL)) }
        var keyReads = 0
        val vault = object : KeyVault {
            override fun exists() = true
            override fun read(): String { keyReads++; return "synthetic" }
            override fun save(value: String) = Unit
            override fun delete() = Unit
        }
        val service = TopicAiService(prefs, vault, settings, gateway(), { true }, { error("No per-call dialog after automatic opt-in") })
        assertFalse(service.autoReady())
        refused("disabled") { service.automaticResearch("科幻小說", topicFixture()) }
        settings.autoTopicWeb = true
        settings.saveBudget(Budget(100, 100, 100))
        refused("budget") { service.automaticResearch("科幻小說", topicFixture()) }
        assertEquals(0, calls); assertEquals(0, keyReads)
        settings.saveBudget(Budget())
        service.automaticResearch("科幻小說", topicFixture()); assertEquals(1, calls); assertEquals(1, keyReads)
        settings.stopped = true
        assertFalse(service.autoReady())
        refused("disabled") { service.automaticResearch("科幻小說", topicFixture()) }
        assertEquals(1, calls)
    }
    @Test fun serviceReportsSafeParseCodeAndKeepsChargedUsageWithoutRetry() = runBlocking {
        settings.paidTopicWeb = true; settings.autoTopicWeb = true
        val prefs = AiPreferences(context.getSharedPreferences("topic-error-test", 0)).apply { save(AiConfig(enabled = true, model = TopicWeb.MODEL)) }
        val vault = object : KeyVault {
            override fun exists() = true
            override fun read() = "synthetic"
            override fun save(value: String) = Unit
            override fun delete() = Unit
        }
        val transport = CuratorTransport { _, _ ->
            calls++; WireResponse(200, webFixture().put("status", "incomplete")
                .put("usage", JSONObject().put("input_tokens", 30).put("output_tokens", 40)).toString())
        }
        val service = TopicAiService(prefs, vault, settings, gateway(transport), { true }, { error("No dialog") })
        refused("web_incomplete") { service.automaticResearch("科幻小說", topicFixture()) }
        assertEquals(1, calls)
        val usage = db.dao().latestUsage().single()
        assertEquals("ESTIMATED_WEB", usage.status); assertTrue(usage.chargedMicros > 0)
    }
}
