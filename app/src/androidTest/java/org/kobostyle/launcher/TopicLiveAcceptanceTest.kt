package org.kobostyle.launcher

import android.app.Application
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import androidx.room.Room
import androidx.lifecycle.lifecycleScope
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.kobostyle.launcher.data.books.LibraryRepository
import org.kobostyle.launcher.data.db.*
import org.kobostyle.launcher.librarian.*
import org.kobostyle.launcher.spirits.*
import org.kobostyle.launcher.testing.AcceptanceActivity
import org.kobostyle.launcher.topics.*
import java.io.File

/** Never part of unattended acceptance: explicit invocation AND visible per-call user consent required. */
@RunWith(AndroidJUnit4::class)
class TopicLiveAcceptanceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app get() = instrumentation.targetContext.applicationContext as Application
    private fun report(text: String) = instrumentation.sendStatus(0, Bundle().apply { putString("stream", "\n$text\n") })
    @Test fun savedPublicResearchPreviewWithoutNetwork() {
        val file = File(app.getExternalFilesDir(null), "topic-live-public-result.json")
        assumeTrue("A previously approved public-fixture result is required", file.isFile)
        val result = JSONObject(file.readText())
        check(result.getString("title") == "三體" && result.getString("author") == "劉慈欣" && result.getString("topic") == "科幻小說")
        val sources = TopicWeb.sources(result.getJSONArray("sources").toString())
        val answer = result.getString("answer")
        assertTrue(sources.isNotEmpty())
        val display = TopicWeb.displayText(answer, sources)
        assertTrue(display.contains("[來源 1]"))
        assertFalse(sources.any { display.contains(it.url) })
        val library = Room.inMemoryDatabaseBuilder(app, LibraryDatabase::class.java).build()
        AcceptanceActivity.repository = LibraryRepository(app, library.library())
        val scenario = ActivityScenario.launch(AcceptanceActivity::class.java)
        try {
            scenario.onActivity { activity ->
                val panel = TopicPanel(activity, activity.lifecycleScope, { _, _ -> })
                panel.setBackgroundColor(android.graphics.Color.WHITE)
                activity.setContentView(panel)
                val shelf = TopicRules.shelf("科幻小說")
                panel.render(TopicState(shelf = shelf, message = "顯示已保存的研究結果，沒有新增 API 呼叫。",
                    research = TopicResearch(shelf.id, "public-fixture", "public-fixture", "三體", answer,
                        TopicWeb.encode(sources), file.lastModified())))
            }
            SystemClock.sleep(700)
            val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
            File(app.getExternalFilesDir(null), "topic-live-public-compact.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            report("TOPIC_PUBLIC_PREVIEW compactCitations=PASS sources=${sources.size} serviceCreated=false")
        } finally {
            scenario.finishInApp(); AcceptanceActivity.repository = null; library.close()
        }
    }
    @Test fun approvedVocabularyOnce() = runApproved(false)
    @Test fun approvedWebOnce() = runApproved(true)
    private fun runApproved(web: Boolean) = runBlocking {
        assumeTrue("Explicit new paid-test approval required", InstrumentationRegistry.getArguments().getString("approvedTopicLive") == "20261129")
        val prefs = AiPreferences(app.getSharedPreferences("librarian_ai", 0))
        check(prefs.config().enabled && prefs.config().model == TopicWeb.MODEL) { "Existing model or opt-in differs; no request sent" }
        val vault = AndroidKeyVault(app); check(vault.exists()) { "No key; no request sent" }
        val runtime = SpiritRuntime.get(app); val settings = runtime.settings
        check(settings.enabled && !settings.stopped) { "AI disabled/stopped; no request sent" }
        val originalTopics = settings.paidTopics; val originalWeb = settings.paidTopicWeb
        val rawPrefs = app.getSharedPreferences("spirits_v4", 0)
        val hadTopics = rawPrefs.contains("paid_topics"); val hadWeb = rawPrefs.contains("paid_topic_web")
        val library = Room.inMemoryDatabaseBuilder(app, LibraryDatabase::class.java).build()
        // Public bibliographic fixture only. It is not inserted into the user's real library.
        val book = Book("topic-live-public-fixture", "content://synthetic/public-fixture", "synthetic", "synthetic", "三體", "劉慈欣", "application/epub+zip", 1, 1,
            displayName = "[小說]-三體-劉慈欣.epub")
        library.library().index(book)
        AcceptanceActivity.repository = LibraryRepository(app, library.library())
        AcceptanceActivity.spiritTestRuntime = runtime
        val scenario = ActivityScenario.launch(AcceptanceActivity::class.java)
        val before = runtime.database.dao().latestUsage()
        val action = if (web) "topic_web" else "topic"
        var callbackCount = 0
        try {
            if (web) settings.paidTopicWeb = true else settings.paidTopics = true
            val service = TopicAiService(prefs, vault, settings, runtime.gateway, { true }) { preview ->
                check(++callbackCount == 1 && preview.action == action && preview.model == TopicWeb.MODEL && preview.estimatedMicros <= 20_000)
                report("TOPIC_LIVE_CONFIRM action=$action estimatedMicros=${preview.estimatedMicros} awaitingOnDeviceConsent=true")
                withTimeout(180_000) { runtime.confirm(preview) }
            }
            val started = SystemClock.elapsedRealtime()
            if (web) {
                val answer = service.research("科幻小說", book)
                assertTrue(answer.sources.isNotEmpty())
                val shelf = TopicRules.shelf("科幻小說")
                library.library().saveTopic(shelf)
                val saved = TopicResearch(shelf.id, book.identity, TopicWeb.version(book), book.title, answer.text, TopicWeb.encode(answer.sources), System.currentTimeMillis())
                library.library().saveTopicResearch(saved)
                // Saved result can be viewed without reading a key or touching the transport.
                val vm = withContext(Dispatchers.Main) {
                    TopicViewModel(TopicRepository(library.library()), { 0 to 0 }, { error("No extra call") }, { _, _ -> error("Cache must not call API") })
                }
                withContext(Dispatchers.Main) { vm.enter("科幻小說") }
                withTimeout(30_000) { while (vm.state.value.loading) delay(50) }
                withContext(Dispatchers.Main) { vm.research(book.identity) }
                withTimeout(30_000) { while (vm.state.value.loading) delay(50) }
                assertEquals(saved, vm.state.value.research)
                assertTrue(library.library().topicDecisions(shelf.id).isEmpty())
                scenario.onActivity { activity ->
                    val panel = TopicPanel(activity, activity.lifecycleScope, { _, _ -> })
                    panel.setBackgroundColor(android.graphics.Color.WHITE)
                    activity.setContentView(panel)
                    panel.render(vm.state.value)
                }
                delay(700)
                val result = JSONObject().put("topic", shelf.query).put("title", book.title).put("author", book.author)
                    .put("answer", answer.text).put("sources", org.json.JSONArray(TopicWeb.encode(answer.sources)))
                File(app.getExternalFilesDir(null), "topic-live-public-result.json").writeText(result.toString(2))
                val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
                File(app.getExternalFilesDir(null), "topic-live-public-result.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }; image.recycle()
                withContext(Dispatchers.Main) { vm.cancel() }
                report("TOPIC_LIVE_WEB parsed=PASS citations=${answer.sources.size} cacheWithoutNetwork=PASS noAutomaticClassification=PASS elapsedMs=${SystemClock.elapsedRealtime()-started}")
            } else {
                val terms = service.expand("科幻小說")
                assertTrue(terms.size <= 8)
                report("TOPIC_LIVE_TERMS parsed=PASS terms=${terms.size} elapsedMs=${SystemClock.elapsedRealtime()-started}")
            }
            val added = runtime.database.dao().latestUsage().filter { entry -> before.none { it.requestId == entry.requestId } }
            assertEquals(1, added.size); assertEquals(action, added.single().action)
            report("TOPIC_LIVE_LEDGER action=$action rows=1 status=${added.single().status} chargedMicros=${added.single().chargedMicros} input=${added.single().inputTokens} output=${added.single().outputTokens} consentCount=$callbackCount")
        } finally {
            settings.paidTopics = originalTopics; settings.paidTopicWeb = originalWeb
            rawPrefs.edit().also { if (!hadTopics) it.remove("paid_topics"); if (!hadWeb) it.remove("paid_topic_web") }.commit()
            scenario.finishInApp(); AcceptanceActivity.repository = null; AcceptanceActivity.spiritTestRuntime = null
            library.close()
        }
    }
}
