package org.kobostyle.launcher

import android.app.Application
import android.os.Bundle
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.kobostyle.launcher.data.db.*
import org.kobostyle.launcher.librarian.*
import org.kobostyle.launcher.spirits.*
import org.kobostyle.launcher.topics.*
import java.util.UUID

/** Real Android Room/gateway scheduling, synthetic transport only; never reads a real key or uses network. */
@RunWith(AndroidJUnit4::class)
class TopicAutomaticDeviceTest {
    @Test fun validatedNetworkTriggerEightBookCapCacheAndLedger() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as Application
        val library = Room.inMemoryDatabaseBuilder(app, LibraryDatabase::class.java).build()
        val ledger = Room.inMemoryDatabaseBuilder(app, SpiritDatabase::class.java).setDriver(BundledSQLiteDriver()).addCallback(SpiritDatabase.SEARCH).build()
        val prefName = "topic-auto-acceptance-${UUID.randomUUID()}"
        val raw = app.getSharedPreferences(prefName, 0)
        val settings = SpiritSettings(raw).apply {
            enabled = true; paidTopicWeb = true; autoTopicWeb = true
            savePrice(TopicWeb.MODEL, Price(400000, 1600000, "2026-11-29"))
        }
        val prefs = AiPreferences(raw).apply { save(AiConfig(enabled = true, model = TopicWeb.MODEL)) }
        var online = false; var calls = 0
        val vault = object : KeyVault {
            override fun exists() = true
            override fun read() = "synthetic-test-key"
            override fun save(value: String) = Unit
            override fun delete() = Unit
        }
        val transport = CuratorTransport { key, body ->
            check(key == "synthetic-test-key"); calls++
            val input = JSONObject(JSONObject(body).getString("input"))
            check(input.getString("title").startsWith("科幻合成書"))
            val answer = JSONObject().put("identity", "match").put("section", if (calls % 2 == 0) "context" else "works")
                .put("reason", "合成驗收用判斷，不是真實聯網結果。")
            val chunk = JSONObject().put("type", "output_text").put("text", answer.toString()).put("annotations", JSONArray().put(
                JSONObject().put("type", "url_citation").put("title", "合成來源").put("url", "https://example.org/fixture")))
            // Even a confident model answer must not classify without native citations.
            if (calls % 3 == 0) chunk.remove("annotations")
            WireResponse(200, JSONObject().put("status", "completed").put("usage", JSONObject().put("input_tokens", 30).put("output_tokens", 40))
                .put("output", JSONArray().put(JSONObject().put("type", "web_search_call").put("status", "completed"))
                    .put(JSONObject().put("type", "message").put("role", "assistant").put("content", JSONArray().put(chunk)))).toString())
        }
        val gateway = OpenAiGateway(ledger, settings, transport)
        val service = TopicAiService(prefs, vault, settings, gateway, { online }, { error("No per-book consent after automatic opt-in") })
        val store = ViewModelStore()
        val vm = withContext(Dispatchers.Main) {
            TopicViewModel(TopicRepository(library.library()), { error("No file reads") }, { error("No expansion") }, service::research,
                service::autoReady, service::automaticResearch).also { store.put("auto", it) }
        }
        suspend fun settled() = withTimeout(30000) { while (vm.state.value.loading || vm.state.value.autoRunning) delay(50) }
        try {
            repeat(10) { library.library().index(Book("fixture-$it", "content://synthetic/$it", "fixture", "$it", "科幻合成書 $it", "合成作者", "application/pdf", 1, 10,
                displayName = "[小說]-科幻合成書 $it-合成作者.pdf")) }
            withContext(Dispatchers.Main) { vm.enter("科幻小說") }; settled(); assertEquals(0, calls)
            online = true; withContext(Dispatchers.Main) { vm.online() }; settled()
            assertEquals(8, calls); assertEquals(8, ledger.dao().latestUsage().size)
            assertEquals(3, vm.state.value.counts["works"]); assertEquals(3, vm.state.value.counts["context"])
            assertEquals(4, vm.state.value.counts["uncertain"])
            assertTrue(vm.state.value.autoStatus.contains("2 本來源不足"))
            withContext(Dispatchers.Main) { repeat(50) { vm.online() }; vm.refresh() }; settled(); assertEquals(8, calls)
            repeat(10) {
                withContext(Dispatchers.Main) { vm.enter("科幻小說") }; settled(); assertEquals(10, calls)
            }
            assertEquals(3, vm.state.value.counts["uncertain"])
            assertEquals(10, ledger.dao().latestUsage().size)
            withContext(Dispatchers.Main) { vm.enter("科幻小說") }; settled(); assertEquals(10, calls)
            assertTrue(library.library().topicDecisions(TopicRules.shelf("科幻小說").id).isEmpty())
            instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\nTOPIC_AUTO syntheticCalls=10 firstRound=8 repeatedCallbacks=50 repeatedVisits=10 offline=PASS cache=PASS sections=PASS insufficientEvidence=3 ledger=PASS realCalls=0\n") })
        } finally {
            withContext(Dispatchers.Main) { store.clear() }
            library.close(); ledger.close(); app.deleteSharedPreferences(prefName)
        }
    }
}
